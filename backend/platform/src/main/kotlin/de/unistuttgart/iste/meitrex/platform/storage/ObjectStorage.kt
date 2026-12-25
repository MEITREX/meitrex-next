package de.unistuttgart.iste.meitrex.platform.storage

import java.io.InputStream
import java.net.URI
import java.time.Duration
import java.time.Instant
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.http.ContentDisposition
import org.springframework.stereotype.Component
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider
import software.amazon.awssdk.core.sync.RequestBody
import software.amazon.awssdk.http.apache5.Apache5HttpClient
import software.amazon.awssdk.regions.Region
import software.amazon.awssdk.services.s3.S3Client
import software.amazon.awssdk.services.s3.S3Configuration
import software.amazon.awssdk.services.s3.model.NoSuchKeyException
import software.amazon.awssdk.services.s3.model.ObjectIdentifier
import software.amazon.awssdk.services.s3.model.S3Exception
import software.amazon.awssdk.services.s3.presigner.S3Presigner

@ConfigurationProperties("meitrex.storage")
data class StorageProperties(
    /** Address of the S3 API for services inside the deployment. */
    val endpoint: URI = URI("http://localhost:9000"),
    /** Address of the same API as browsers reach it; part of the signature, so it must match exactly. */
    val publicEndpoint: URI = endpoint,
    val accessKey: String = "",
    val secretKey: String = "",
    val region: String = "us-east-1",
    /** Put before the names of all buckets, for a store that several installations share. */
    val bucketPrefix: String = "",
)

data class StoredObject(val size: Long, val contentType: String?, val etag: String, val lastModified: Instant)

/** Files in an S3-compatible store. RustFS is what we deploy; nothing here depends on it. */
interface ObjectStorage {
    fun ensureBucket(bucket: String)
    fun put(bucket: String, key: String, content: InputStream, size: Long, contentType: String)
    fun open(bucket: String, key: String): InputStream

    /** At most [count] bytes from the start, without loading the rest. Null if there is no such object. */
    fun firstBytes(bucket: String, key: String, count: Int): ByteArray?

    /** Null if there is no such object, for example because a browser has not finished uploading. */
    fun stat(bucket: String, key: String): StoredObject?
    fun delete(bucket: String, key: String)

    /** Many at once; those that do not exist are ignored. */
    fun deleteAll(bucket: String, keys: Collection<String>)

    /**
     * Copies an object of at most 5 GB inside the store, content type included. False, and nothing copied, if there is no
     * such object or its etag is no longer [ifMatch].
     */
    fun copy(bucket: String, fromKey: String, toKey: String, ifMatch: String): Boolean

    /** The store takes a file of any size at this address. If someone else than our own services uploads, use the one with a size. */
    fun uploadUrl(bucket: String, key: String, validFor: Duration = Duration.ofMinutes(15), internal: Boolean = false): URI

    /**
     * The store refuses a body that is not exactly [size] bytes long. Browsers send the length of a file by themselves, so
     * the client needs to do nothing but say the size beforehand. Check it against the limit before you call this.
     */
    fun uploadUrl(bucket: String, key: String, size: Long, validFor: Duration = Duration.ofMinutes(15)): URI
    fun downloadUrl(
        bucket: String,
        key: String,
        validFor: Duration = Duration.ofHours(1),
        internal: Boolean = false,
        /** Makes the browser save the file under this name instead of showing it. */
        downloadAs: String? = null,
    ): URI
}

@Component
class S3ObjectStorage(private val properties: StorageProperties) : ObjectStorage {
    private val credentials = StaticCredentialsProvider.create(
        // blank keys are only possible in tests that never touch storage
        AwsBasicCredentials.create(properties.accessKey.ifBlank { "unset" }, properties.secretKey.ifBlank { "unset" }),
    )
    private val region = Region.of(properties.region)
    private val client = client(silence = Duration.ofSeconds(30))

    /** The store says nothing until a copy is complete, which takes a while for a video. */
    private val patientClient = client(silence = Duration.ofMinutes(10))
    private val internalPresigner = presigner(properties.endpoint)
    private val publicPresigner = presigner(properties.publicEndpoint)

    /** [silence]: how long the store may keep us waiting for the next bytes. */
    private fun client(silence: Duration) = S3Client.builder().endpointOverride(properties.endpoint).region(region)
        .credentialsProvider(credentials).forcePathStyle(true)
        .httpClientBuilder(Apache5HttpClient.builder().connectionTimeout(Duration.ofSeconds(5)).socketTimeout(silence))
        .build()

    private fun presigner(endpoint: URI) = S3Presigner.builder().endpointOverride(endpoint).region(region).credentialsProvider(credentials)
        .serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build()).build()

    private fun name(bucket: String) = properties.bucketPrefix + bucket

    override fun ensureBucket(bucket: String) {
        try {
            client.headBucket { it.bucket(name(bucket)) }
        } catch (e: S3Exception) {
            if (e.statusCode() != 404) throw e
            client.createBucket { it.bucket(name(bucket)) }
        }
    }

    override fun put(bucket: String, key: String, content: InputStream, size: Long, contentType: String) {
        client.putObject({ it.bucket(name(bucket)).key(key).contentType(contentType) }, RequestBody.fromInputStream(content, size))
    }

    override fun open(bucket: String, key: String): InputStream = client.getObject { it.bucket(name(bucket)).key(key) }

    override fun firstBytes(bucket: String, key: String, count: Int): ByteArray? = try {
        client.getObject { it.bucket(name(bucket)).key(key).range("bytes=0-${count - 1}") }.use { it.readNBytes(count) }
    } catch (e: S3Exception) {
        when (e.statusCode()) {
            404 -> null
            416 -> ByteArray(0) // an empty object has no such range
            else -> throw e
        }
    }

    override fun stat(bucket: String, key: String): StoredObject? = try {
        client.headObject { it.bucket(name(bucket)).key(key) }.let { StoredObject(it.contentLength(), it.contentType(), it.eTag().trim('"'), it.lastModified()) }
    } catch (_: NoSuchKeyException) {
        null
    }

    override fun delete(bucket: String, key: String) {
        client.deleteObject { it.bucket(name(bucket)).key(key) }
    }

    override fun deleteAll(bucket: String, keys: Collection<String>) = keys.chunked(1000).forEach { chunk ->
        val result = client.deleteObjects { request ->
            request.bucket(name(bucket)).delete { it.quiet(true).objects(chunk.map { key -> ObjectIdentifier.builder().key(key).build() }) }
        }
        result.errors().firstOrNull()?.let { error("Could not delete ${result.errors().size} objects of $bucket: ${it.code()} ${it.message()}") }
    }

    override fun copy(bucket: String, fromKey: String, toKey: String, ifMatch: String): Boolean = try {
        patientClient.copyObject {
            it.sourceBucket(name(bucket)).sourceKey(fromKey).copySourceIfMatch("\"$ifMatch\"").destinationBucket(name(bucket)).destinationKey(toKey)
        }
        true
    } catch (e: S3Exception) {
        if (e.statusCode() != 404 && e.statusCode() != 412) throw e
        false
    }

    override fun uploadUrl(bucket: String, key: String, validFor: Duration, internal: Boolean): URI =
        (if (internal) internalPresigner else publicPresigner).presignPutObject { request ->
            request.signatureDuration(validFor).putObjectRequest { it.bucket(name(bucket)).key(key) }
        }.url().toURI()

    override fun uploadUrl(bucket: String, key: String, size: Long, validFor: Duration): URI = publicPresigner.presignPutObject { request ->
        request.signatureDuration(validFor).putObjectRequest { it.bucket(name(bucket)).key(key).contentLength(size) }
    }.url().toURI()

    override fun downloadUrl(bucket: String, key: String, validFor: Duration, internal: Boolean, downloadAs: String?): URI =
        (if (internal) internalPresigner else publicPresigner).presignGetObject { request ->
            request.signatureDuration(validFor).getObjectRequest { get ->
                get.bucket(name(bucket)).key(key)
                downloadAs?.let { get.responseContentDisposition(attachment(it)) }
            }
        }.url().toURI()

    /** Names outside ASCII are encoded; the store refuses them otherwise. */
    private fun attachment(fileName: String): String =
        ContentDisposition.attachment().filename(fileName, Charsets.UTF_8).build().toString()
}
