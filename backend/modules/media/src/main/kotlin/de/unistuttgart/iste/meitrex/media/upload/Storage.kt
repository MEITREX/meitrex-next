package de.unistuttgart.iste.meitrex.media.upload

import de.unistuttgart.iste.meitrex.platform.storage.ObjectStorage
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import java.time.Duration

const val MEDIA_BUCKET = "media"
const val SUBMISSION_BUCKET = "submissions"

/** A video is read in pieces while it plays, so the address has to outlive a lecture with pauses. */
val DOWNLOAD_VALIDITY: Duration = Duration.ofHours(6)
val UPLOAD_VALIDITY: Duration = Duration.ofMinutes(15)

private val log = LoggerFactory.getLogger("de.unistuttgart.iste.meitrex.media.upload")

/** Browsers upload directly to the store, so the buckets must exist before the first upload. */
@Component
class Buckets(private val storage: ObjectStorage) {
    @Volatile
    private var ready = false

    /** Repeated, because the store may start later than we do. */
    @Scheduled(fixedDelay = 15_000)
    fun ensure() {
        if (ready) return
        try {
            storage.ensureBucket(MEDIA_BUCKET)
            storage.ensureBucket(SUBMISSION_BUCKET)
            ready = true
        } catch (e: RuntimeException) {
            log.warn("The object store is not ready: {}", e.message)
        }
    }
}

/**
 * Deletes objects outside of transactions, which would otherwise hold their database connection meanwhile. What has to go is
 * written down first, so nothing is left behind if the store or we fail. Not for upload keys that may still be used.
 */
@Component
class Disposal(private val jdbc: JdbcClient, private val storage: ObjectStorage) {
    /** Takes effect with the current transaction. */
    fun dispose(bucket: String, keys: Collection<String>, after: Duration = Duration.ZERO) {
        if (keys.isEmpty()) return
        jdbc.sql(
            """insert into media.disposal (bucket, object_key, due_at)
               select ?, key, now() + make_interval(secs => ?) from unnest(string_to_array(?, ',')) key
               on conflict (bucket, object_key) do update set due_at = excluded.due_at""",
        ).params(bucket, after.toSeconds().toDouble(), keys.joinToString(",")).update()
    }

    fun keep(bucket: String, key: String) {
        jdbc.sql("delete from media.disposal where bucket = ? and object_key = ?").params(bucket, key).update()
    }

    @Scheduled(
        fixedDelayString = "\${meitrex.media.upload-check-interval:PT10S}",
        initialDelayString = "\${meitrex.media.upload-check-interval:PT10S}",
    )
    fun disposeDue() = try {
        do {
            val due = jdbc.sql("select bucket, object_key from media.disposal where due_at <= now() order by due_at limit $BATCH")
                .query { row, _ -> row.getString("bucket") to row.getString("object_key") }.list()
            due.groupBy({ it.first }, { it.second }).forEach { (bucket, keys) ->
                storage.deleteAll(bucket, keys)
                jdbc.sql("delete from media.disposal where bucket = ? and object_key = any(string_to_array(?, ','))").params(bucket, keys.joinToString(",")).update()
            }
        } while (due.size == BATCH)
    } catch (e: RuntimeException) {
        log.warn("Could not delete objects, will try again: {}", e.message)
    }

    private companion object {
        const val BATCH = 1000
    }
}
