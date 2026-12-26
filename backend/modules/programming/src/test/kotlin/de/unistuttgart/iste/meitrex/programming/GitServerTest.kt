package de.unistuttgart.iste.meitrex.programming

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.StudentCodeSubmittedEvent
import de.unistuttgart.iste.meitrex.generated.dto.GlobalUserRole
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind.SOLUTION
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind.TEMPLATE
import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind.TESTS
import de.unistuttgart.iste.meitrex.generated.dto.UserInfo
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.programming.git.GitTokens
import de.unistuttgart.iste.meitrex.programming.git.RepositoryRemoval
import de.unistuttgart.iste.meitrex.programming.persistence.TokenPurpose
import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID
import java.util.zip.GZIPOutputStream
import kotlin.io.path.exists
import kotlin.io.path.writeText
import kotlin.random.Random

/** Everything here goes over HTTP, mostly with the git command line client. */
class GitServerTest(
    @Autowired private val tokens: GitTokens,
    @Autowired private val removal: RepositoryRemoval,
    @Autowired private val domainEvents: DomainEvents,
) : ProgrammingTest() {
    private fun staffToken(exercise: UUID, user: LoggedInUser) = tokens.issue(user.id, exercise, null, TokenPurpose.STAFF).token

    private fun status(url: String, authorization: String? = null): Int {
        val request = HttpRequest.newBuilder(URI(url)).apply { authorization?.let { header("Authorization", it) } }.build()
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.discarding()).statusCode()
    }

    @Test
    fun `a student clones, pushes and gets a build`() {
        val exercise = readyExercise()
        val (participation, repository) = start(exercise)
        val git = Git.clone(url(repository, token(repository)))
        assertThat(git.directory.resolve("src/exercise/BinarySearch.java")).content().contains("TODO")
        assertThat(git.directory.resolve(".vscode/eduide.json")).exists()
        assertThat(git.ok("rev-list", "--count", "HEAD")).isEqualTo("1")

        val commit = git.commit("src/exercise/BinarySearch.java" to "class BinarySearch {}", "notes.txt" to "private")
        val push = git.push()

        assertThat(push.exitCode).describedAs(push.output).isZero()
        assertThat(push.output).contains("queued for building")
        assertThat(jdbc.sql("select commit_sha from programming.submission where participation_id = :id").param("id", participation).query(String::class.java).list())
            .containsExactly(commit)
        val event = events.of<StudentCodeSubmittedEvent>().single()
        assertThat(event.commitSha).isEqualTo(commit)
        assertThat(event.studentId).isEqualTo(student.id)
        assertThat(event.files).containsOnlyKeys("src/exercise/BinarySearch.java")
        assertThat(event.repositoryUrl).startsWith("https://learn.example.org/git/").doesNotContain("@")
    }

    @Test
    fun `reading follows the role`() {
        val exercise = readyExercise()
        val own = start(exercise).repository
        fun canRead(repository: UUID, token: String) = Git.tryClone(url(repository, token)).second.exitCode == 0
        val studentToken = token(own)
        val others = token(start(exercise, otherStudent).repository, otherStudent)

        assertThat(canRead(own, studentToken)).isTrue()
        assertThat(canRead(own, others)).isFalse()
        for (kind in listOf(TEMPLATE, SOLUTION, TESTS)) {
            val repository = repository(exercise, kind)
            assertThat(canRead(repository, studentToken)).describedAs("student reads $kind").isFalse()
            // even a token for the whole exercise gives a student nothing
            assertThat(canRead(repository, staffToken(exercise, student))).describedAs("student reads $kind").isFalse()
            assertThat(canRead(repository, staffToken(exercise, tutor))).describedAs("tutor reads $kind").isTrue()
            assertThat(canRead(repository, staffToken(exercise, admin))).describedAs("admin reads $kind").isTrue()
            assertThat(canRead(repository, staffToken(exercise, stranger))).describedAs("stranger reads $kind").isFalse()
        }
        assertThat(canRead(own, staffToken(exercise, tutor))).isTrue()
        val (_, refusal) = Git.tryClone(url(repository(exercise, TESTS), studentToken))
        assertThat(refusal.output).contains("not found")
    }

    @Test
    fun `writing follows the role`() {
        val exercise = readyExercise()
        val own = start(exercise).repository
        fun push(repository: UUID, user: LoggedInUser): Git.Outcome {
            val git = Git.clone(url(repository, staffToken(exercise, user)))
            git.commit("src/new.txt" to "x")
            return git.push()
        }
        for (kind in listOf(TEMPLATE, SOLUTION, TESTS)) {
            assertThat(push(repository(exercise, kind), tutor).output).contains("Only course administrators")
            assertThat(push(repository(exercise, kind), admin).exitCode).describedAs("admin pushes $kind").isZero()
        }
        assertThat(push(own, admin).output).contains("Only the student can push")
    }

    @Test
    fun `a super user who is no member is treated as administrator`() {
        val exercise = readyExercise()
        every { users.userInfos(listOf(stranger.id)) } returns listOf(UserInfo(stranger.id, "root", "", "", "", listOf(GlobalUserRole.SUPER_USER)))
        val git = Git.clone(url(repository(exercise, SOLUTION), staffToken(exercise, stranger)))
        git.commit("a.txt" to "a")
        assertThat(git.push().exitCode).isZero()
    }

    @Test
    fun `only a valid token signs in`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val token = token(repository)
        fun accepts(password: String) = Git(Files.createTempDirectory("git")).run("ls-remote", url(repository, password)).exitCode == 0

        assertThat(accepts(token)).isTrue()
        assertThat(token(repository)).describedAs("the same token is given out again").isEqualTo(token)
        assertThat(accepts("password")).isFalse()
        assertThat(accepts(token.dropLast(5) + if (token.endsWith("AAAAA")) "BBBBB" else "AAAAA")).isFalse()
        assertThat(accepts("mxg_" + "a".repeat(22) + token.drop(26))).isFalse()
        assertThat(status(url(repository) + "/info/refs?service=git-upload-pack")).isEqualTo(401)

        jdbc.sql("update programming.git_token set expires_at = now() - interval '1 minute'").update()
        assertThat(accepts(token)).describedAs("expired").isFalse()
        val second = token(repository)
        assertThat(accepts(second)).isTrue()
        api.asUser(student).document("""mutation { revokeGitCredentials(assessmentId: "$exercise") }""").executeAndVerify()
        assertThat(accepts(second)).describedAs("revoked").isFalse()
    }

    @Test
    fun `a token ends with the membership`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val token = token(repository)
        every { courses.membershipsOfUser(student.id, any()) } returns emptyList()
        assertThat(Git.tryClone(url(repository, token)).second.exitCode).isNotZero()
    }

    @Test
    fun `nothing but the smart protocol is served`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val basic = "Basic " + Base64.getEncoder().encodeToString("git:${token(repository)}".toByteArray())
        val base = url(repository)
        for (path in listOf("/HEAD", "/config", "/objects/info/packs", "/info/refs", "/info/refs?service=git-upload-archive", "/../../../../etc/passwd", "/%2e%2e/HEAD")) {
            assertThat(status(base + path, basic)).describedAs(path).isIn(400, 401, 404)
        }
        assertThat(status("http://localhost:$port/git/", basic)).isEqualTo(404)
    }

    @Test
    fun `pushes that break the rules are refused and change nothing`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val url = url(repository, token(repository))
        val head = storage.head(repository)
        fun refused(reason: String, prepare: (Git) -> Git.Outcome) {
            val outcome = prepare(Git.clone(url))
            assertThat(outcome.exitCode).describedAs(outcome.output).isNotZero()
            assertThat(outcome.output).contains(reason)
            assertThat(storage.head(repository)).isEqualTo(head)
        }

        refused("Only the branch main") { git -> git.commit("a" to "a"); git.push("origin", "HEAD:other") }
        refused("Only the branch main") { git -> git.ok("tag", "v1"); git.push("origin", "v1") }
        refused("one branch at a time") { git -> git.commit("a" to "a"); git.push("origin", "HEAD:main", "HEAD:other") }
        refused("remote rejected") { git -> git.push("origin", ":main") }
        refused("rejected") { git -> git.ok("commit", "--amend", "-m", "Rewritten"); git.push("--force", "origin", "HEAD:main") }
        refused("Symbolic links") { git ->
            Files.createSymbolicLink(git.directory.resolve("src/link"), Path.of("/etc/passwd"))
            git.commit()
            git.push()
        }
        refused("Submodules") { git ->
            git.ok("update-index", "--add", "--cacheinfo", "160000,$head,module")
            git.ok("commit", "-m", "module")
            git.push()
        }
        refused("larger than 10 MiB") { git -> git.commit("big.bin" to "x".repeat(11 * 1024 * 1024)); git.push() }
        refused("control characters") { git -> git.commit("a\nb" to "a"); git.push() }
        refused("invalid name") { git ->
            // the git client refuses to create such a tree, so it is written by hand
            git.directory.resolve("f").writeText("x")
            val blob = git.ok("hash-object", "-w", "f")
            val tree = "100644 .GiT\u0000".toByteArray(Charsets.ISO_8859_1) + blob.chunked(2).map { it.toInt(16).toByte() }
            Files.write(git.directory.resolve("t"), tree)
            val treeId = git.ok("hash-object", "-t", "tree", "--literally", "-w", "t")
            val commit = git.ok("commit-tree", treeId, "-p", "HEAD", "-m", "bad")
            git.push("origin", "$commit:refs/heads/main")
        }
        assertThat(events.of<StudentCodeSubmittedEvent>()).isEmpty()
    }

    @Test
    fun `the tests repository keeps the place of the student's files free`() {
        val exercise = readyExercise()
        val git = Git.clone(url(repository(exercise, TESTS), staffToken(exercise, admin)))
        git.commit("assignment/Fake.java" to "x")
        assertThat(git.push().output).contains("is where the student's files go")
    }

    @Test
    fun `the push window closes with the due date and opens with an extension`() {
        val due = OffsetDateTime.now().plusHours(1)
        val exercise = readyExercise(extra = """dueDate: "$due"""")
        val (participation, repository) = start(exercise)
        val git = Git.clone(url(repository, token(repository)))
        git.commit("src/a" to "1")
        jdbc.sql("update programming.exercise set due_date = now() - interval '1 minute'").update()
        assertThat(git.push().output).contains("The due date has passed")
        assertThat(Git.tryClone(url(repository, token(repository))).second.exitCode).describedAs("reading stays possible").isZero()

        val extension = """mutation { setProgrammingExtension(participationId: "$participation", dueDate: "${OffsetDateTime.now().plusHours(1)}") { canPush } }"""
        api.asUser(tutor).document(extension).execute().errors().satisfy { assertThat(it).hasSize(1) }
        api.asUser(admin).document(extension).execute().path("setProgrammingExtension.canPush").entity(Boolean::class.java).isEqualTo(true)
        assertThat(git.push().exitCode).isZero()
    }

    @Test
    fun `a closed course and a full number of submissions refuse pushes`() {
        val exercise = readyExercise()
        update(exercise, "policy: LOCK, policyLimit: 1").errors().verify()
        val repository = start(exercise).repository
        val git = Git.clone(url(repository, token(repository)))
        withoutOpenCourse += student.id
        git.commit("src/a" to "1")
        assertThat(git.push().output).contains("The course is not open")
        withoutOpenCourse.clear()
        assertThat(git.push().exitCode).isZero()
        git.commit("src/a" to "2")
        assertThat(git.push().output).contains("All 1 allowed hand-ins are used")
    }

    private fun fill(repository: UUID) {
        val directory = storage.open(repository).use { it.directory.toPath() }
        RandomAccessFile(directory.resolve("objects/sparse").toFile(), "rw").use { it.setLength(1100L * 1024 * 1024) } // takes no space
    }

    private fun Git.commitNoise() {
        Files.write(directory.resolve("noise"), Random.nextBytes(2 * 1024 * 1024))
        commit()
    }

    /** Sends [body] as a git client would, and returns what the client would show. */
    private fun post(repository: UUID, token: String, service: String, body: ByteArray, encoding: String? = null): String {
        val request = HttpRequest.newBuilder(URI("${url(repository)}/$service")).timeout(Duration.ofMinutes(2))
            .header("Authorization", "Basic " + Base64.getEncoder().encodeToString("git:$token".toByteArray()))
            .header("Content-Type", "application/x-$service-request").apply { encoding?.let { header("Content-Encoding", it) } }
            .POST(HttpRequest.BodyPublishers.ofByteArray(body)).build()
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString()).body()
    }

    private fun line(text: String) = "%04x".format(text.length + 4) + text

    private fun push(repository: UUID, token: String, pack: CraftedPack): String {
        val command = line("${storage.head(repository)} ${"1".repeat(40)} refs/heads/main\u0000report-status") + "0000"
        return post(repository, token, "git-receive-pack", command.toByteArray(Charsets.ISO_8859_1) + pack.bytes())
    }

    @Test
    fun `packs that need too much memory are refused before they are unpacked`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val size = 19 * 1024 * 1024
        val zeros = ByteArray(size)
        val before = storage.sizeOnDisk(repository)
        fun refused(reason: String, pack: CraftedPack) {
            assertThat(pack.bytes().size).isLessThan(10 * 1024 * 1024)
            assertThat(push(repository, token(repository), pack)).contains(reason)
            assertThat(storage.sizeOnDisk(repository)).describedAs("nothing is left of it").isEqualTo(before)
        }

        refused("more than 200000 objects", CraftedPack(announced = Int.MAX_VALUE))
        // administrators have the same limits
        val tests = repository(exercise, TESTS)
        assertThat(push(tests, staffToken(exercise, admin), CraftedPack(announced = Int.MAX_VALUE))).contains("more than 200000 objects")

        refused("The push is too large", CraftedPack().apply {
            // of every object two others are made, so that it stays in memory while the first of them is unpacked
            var base = add(3, zeros)
            repeat(15) {
                addCopy(base, size, 1000 + it)
                base = addCopy(base, size, it)
            }
        })
        refused("The push is too large", CraftedPack().apply {
            repeat(15) { add(7, copy(size, it), ByteArray(20) { _ -> it.toByte() }) }
        })
        refused("too large when they are unpacked", CraftedPack().apply { repeat(110) { add(3, zeros) } })
        refused("A directory has too many files", CraftedPack().apply { add(2, ByteArray(3 * 1024 * 1024)) })
        refused("A directory has too many files", CraftedPack().apply {
            val entries = (10_000..40_000).flatMap { "100644 $it\u0000".toByteArray().asList() + List(20) { 1 } }.toByteArray()
            addCopy(add(2, entries), entries.size, 0, times = 3)
        })
        refused("damaged", CraftedPack().apply { addCopy(-5, 100, 0) })
    }

    @Test
    fun `a pack cannot be hidden behind extra protocol sections`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val token = token(repository)
        val before = storage.sizeOnDisk(repository)
        // a header that claims about two billion objects: unguarded, JGit allocates an array that size at once
        val huge = CraftedPack(announced = Int.MAX_VALUE).bytes()
        val target = "${storage.head(repository)} ${"1".repeat(40)} refs/heads/main\u0000report-status"
        fun bytes(text: String) = text.toByteArray(Charsets.ISO_8859_1)
        fun refused(body: ByteArray, encoding: String? = null) {
            assertThat(post(repository, token, "git-receive-pack", body, encoding)).contains("more than 200000 objects")
            assertThat(storage.sizeOnDisk(repository)).describedAs("nothing is left of it").isEqualTo(before)
        }

        // the pack right after the command flush, as an ordinary client sends it
        refused(bytes(line(target) + "0000") + huge)
        // the same, gzip-compressed
        refused(ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes(line(target) + "0000") + huge) } }.toByteArray(), "gzip")
        // with the push-options capability JGit reads another pkt-line section before the pack; the guard must not lose track
        refused(bytes(line("$target push-options") + "0000" + "0000") + huge)
        refused(bytes(line("$target push-options") + "0000" + line("a=1") + "0000") + huge)
        // bytes that merely look like a pack, inside a push option, do not start the real one early
        refused(bytes(line("$target push-options") + "0000" + line("PACK\u0000\u0000\u0000\u0001") + "0000") + huge)
    }

    @Test
    fun `a push with many versions of large files is accepted`() {
        val repository = start(readyExercise()).repository
        val git = Git.clone(url(repository, token(repository)))
        val lines = MutableList(40_000) { "line $it ${Random.nextLong()}" }
        repeat(40) { version ->
            repeat(50) { lines[Random.nextInt(lines.size)] = "changed $version" }
            git.commit("data.csv" to lines.joinToString("\n"), "src/a$version" to "$version")
        }
        val push = git.push()
        assertThat(push.exitCode).describedAs(push.output).isZero()
        val copy = Git.clone(url(repository, token(repository)))
        assertThat(copy.ok("rev-parse", "HEAD")).isEqualTo(git.ok("rev-parse", "HEAD"))
        assertThat(copy.ok("fsck", "--strict")).doesNotContain("missing")
    }

    @Test
    fun `an endless list of known commits is refused`() {
        val repository = start(readyExercise()).repository
        val body = ByteArrayOutputStream().also { bytes ->
            GZIPOutputStream(bytes).use { zip ->
                zip.write((line("want ${storage.head(repository)}\n") + "0000").toByteArray())
                repeat(150_000) { zip.write(line("have %040x\n".format(it + 1)).toByteArray()) }
                zip.write(line("done\n").toByteArray())
            }
        }.toByteArray()
        assertThat(post(repository, token(repository), "git-upload-pack", body, "gzip")).contains("The request is too large")
    }

    @Test
    fun `refused pushes leave nothing behind`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val git = Git.clone(url(repository, token(repository)))
        git.commitNoise()
        val before = storage.sizeOnDisk(repository)
        assertThat(git.push("origin", "HEAD:other").output).contains("Only the branch main")
        assertThat(storage.sizeOnDisk(repository)).isEqualTo(before)

        assertThat(git.push().exitCode).isZero()
        assertThat(storage.sizeOnDisk(repository)).isGreaterThan(before + 1024 * 1024)
        storage.collectGarbage(repository)
        assertThat(Git.clone(url(repository, token(repository))).ok("fsck", "--strict")).doesNotContain("missing")
    }

    @Test
    fun `the space of a student is limited over all repositories`() {
        val first = start(readyExercise()).repository
        val second = start(readyExercise()).repository
        val others = readyExercise().let { start(it, otherStudent).repository }
        val git = Git.clone(url(second, token(second)))
        git.commitNoise()
        fill(first)
        val before = storage.sizeOnDisk(second)
        assertThat(git.push().output).contains("too much space")
        assertThat(storage.sizeOnDisk(second)).isEqualTo(before)
        assertThat(Git.tryClone(url(first, token(first))).second.exitCode).describedAs("reading stays possible").isZero()
        settings.set(ProgrammingSettings.STUDENT_SPACE.key, 1200, null)
        settings.set(ProgrammingSettings.MAX_FILE.key, 1, null)
        assertThat(git.push().output).contains("noise is larger than 1 MiB")
        settings.reset(ProgrammingSettings.MAX_FILE.key, null)
        assertThat(git.push().exitCode).isZero()
        val otherGit = Git.clone(url(others, token(others, otherStudent)))
        otherGit.commitNoise()
        assertThat(otherGit.push().exitCode).isZero()
    }

    @Test
    fun `an error of the application does not look like a wrong token`() {
        val repository = start(readyExercise()).repository
        val token = token(repository)
        every { courses.membershipsOfUser(student.id, any()) } throws IllegalStateException("broken")
        assertThat(Git.tryClone(url(repository, token)).second.output).contains("500").doesNotContain("Authentication failed")
    }

    @Test
    fun `a second push waits for the first`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val token = token(repository)
        val git = Git.clone(url(repository, token))
        git.commit("src/a" to "1")
        val credentials = Base64.getEncoder().encodeToString("git:$token".toByteArray())
        Socket("localhost", port).use { slow ->
            // announces a pack and does not send it
            slow.getOutputStream().write(
                listOf(
                    "POST ${URI(url(repository)).path}/git-receive-pack HTTP/1.1", "Host: localhost", "Authorization: Basic $credentials",
                    "Content-Type: application/x-git-receive-pack-request", "Content-Length: 1000", "", "0",
                ).joinToString("\r\n").toByteArray(),
            )
            await().until { !storage.exclusively(setOf(repository)) {} }
            assertThat(git.push().output).contains("409")
        }
        await().until { storage.exclusively(setOf(repository)) {} }
        assertThat(git.push().exitCode).isZero()
    }

    @Test
    fun `a super user keeps the rights as a student of the course`() {
        val exercise = readyExercise()
        every { users.userInfos(listOf(student.id)) } returns listOf(UserInfo(student.id, "root", "", "", "", listOf(GlobalUserRole.SUPER_USER)))
        assertThat(Git.tryClone(url(repository(exercise, TESTS), staffToken(exercise, student))).second.exitCode).isZero()
    }

    @Test
    fun `a token can be revoked after the course has ended`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val token = token(repository)
        val ended = student.copy(courseMemberships = emptyList())
        val revoke = """mutation { revokeGitCredentials(assessmentId: "$exercise") }"""
        api.asUser(ended.copy(id = UUID.randomUUID())).document(revoke).execute().errors().satisfy { assertThat(it).describedAs("no token and no access").isNotEmpty() }
        api.asUser(ended).document(revoke).executeAndVerify()
        assertThat(Git.tryClone(url(repository, token)).second.exitCode).isNotZero()
    }

    @Test
    fun `pushing needs the content to be open`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val git = Git.clone(url(repository, token(repository)))
        git.commit("src/a" to "1")
        every { contents.isAvailableToBeWorkedOn(exercise, student.id) } returns false
        every { contents.contentIdsAvailableTo(student.id, any()) } returns emptyList()
        assertThat(git.push().output).contains("This content is not open yet")
        exercise(exercise, "myParticipation { canPush pushBlockedReason }").path("$EXERCISE.myParticipation.canPush").entity(Boolean::class.java).isEqualTo(false)
        assertThat(Git.tryClone(url(repository, token(repository))).second.exitCode).describedAs("reading stays possible").isZero()
    }

    @Test
    fun `an incomplete archive for a build is no archive`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val git = Git.clone(url(repository, token(repository)))
        git.directory.resolve("src/a").toFile().writeBytes(Random.nextBytes(300_000))
        git.commit("src/z" to "last")
        assertThat(git.push().exitCode).isZero()
        val blob = git.ok("rev-parse", "HEAD:src/z")
        // a damaged disk: unpack everything and lose one file
        val directory = storage.open(repository).use { it.directory.toPath() }
        val packs = directory.resolve("objects/pack").toFile().listFiles()!!.filter { it.name.endsWith(".pack") }
        packs.map { pack -> Files.move(pack.toPath(), git.directory.parent.resolve(pack.name)) }.forEach { pack ->
            val unpack = ProcessBuilder("git", "-C", directory.toString(), "unpack-objects", "-q").redirectInput(pack.toFile()).start()
            check(unpack.waitFor() == 0) { unpack.errorStream.bufferedReader().readText() }
        }
        directory.resolve("objects/pack").toFile().listFiles()!!.forEach { it.delete() }
        assertThat(directory.resolve("objects/${blob.take(2)}/${blob.drop(2)}").toFile().delete()).isTrue()

        val job = queue.claim("test")!!
        val request = HttpRequest.newBuilder(URI("http://localhost:$port${BuildProtocol.PATH}/jobs/${job.jobId}/input"))
            .header("Authorization", "Bearer $AGENT_SECRET").header(BuildProtocol.LEASE_HEADER, job.leaseToken).build()
        val answer = runCatching { HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofByteArray()) }
        answer.onSuccess { assertThat(it.statusCode()).isGreaterThanOrEqualTo(500) }
            .onFailure { assertThat(it).describedAs("a connection that breaks off").isInstanceOf(IOException::class.java).isNotInstanceOf(HttpTimeoutException::class.java) }
    }

    @Test
    fun `a deleted exercise takes its repositories along`() {
        val exercise = readyExercise()
        val repository = start(exercise).repository
        val directory = storage.open(repository).use { it.directory.toPath() }
        assertThat(directory).exists()
        domainEvents.publish(ContentChangeEvent(listOf(exercise), CrudOperation.DELETE))
        await().untilAsserted {
            assertThat(exercises.existsById(exercise)).isFalse()
        }
        removal.run()
        assertThat(directory).doesNotExist()
        assertThat(jdbc.sql("select count(*) from programming.build_job").query(Int::class.java).single()).isZero()
    }
}
