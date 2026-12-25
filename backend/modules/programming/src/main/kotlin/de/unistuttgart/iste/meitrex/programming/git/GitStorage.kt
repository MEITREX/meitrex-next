package de.unistuttgart.iste.meitrex.programming.git

import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.dircache.DirCache
import org.eclipse.jgit.dircache.DirCacheEntry
import org.eclipse.jgit.lib.CommitBuilder
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.FileMode
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.ObjectInserter
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.lib.RefUpdate
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.storage.file.FileRepositoryBuilder
import org.eclipse.jgit.treewalk.TreeWalk
import org.springframework.stereotype.Component
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.io.path.deleteIfExists
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.isRegularFile

const val DEFAULT_BRANCH = "main"

/** Bare repositories on disk, found by id only, so nothing a client sends ever becomes a path. */
@Component
class GitStorage(properties: ProgrammingProperties) {
    private val base = properties.repositoriesPath.toAbsolutePath().normalize()

    private fun path(id: UUID): Path = base.resolve(id.toString().take(2)).resolve("$id.git")

    fun open(id: UUID): Repository = FileRepositoryBuilder().setGitDir(path(id).toFile()).setBare().setMustExist(true).build()

    /** Creates a repository with [files] as its only commit and returns that commit. */
    fun create(id: UUID, files: Map<String, ByteArray>, message: String): String = init(id) { inserter ->
        commit(inserter, message, files.map { (path, content) ->
            DirCacheEntry(path).apply {
                fileMode = FileMode.REGULAR_FILE
                setObjectId(inserter.insert(Constants.OBJ_BLOB, content))
            }
        })
    }

    /** Creates a repository with the files of another one, but without its history, which may hold parts of a solution. */
    fun createFrom(id: UUID, source: UUID, sha: String, message: String): String = init(id) { inserter ->
        open(source).use { from ->
            val entries = buildList {
                from.forEachFile(sha) { walk ->
                    add(DirCacheEntry(walk.rawPath).apply {
                        fileMode = walk.getFileMode(0)
                        val blob = from.open(walk.getObjectId(0), Constants.OBJ_BLOB)
                        setObjectId(blob.openStream().use { inserter.insert(Constants.OBJ_BLOB, blob.size, it) })
                    })
                }
            }
            commit(inserter, message, entries)
        }
    }

    private fun init(id: UUID, firstCommit: (ObjectInserter) -> ObjectId): String {
        Files.createDirectories(path(id).parent)
        return Git.init().setBare(true).setInitialBranch(DEFAULT_BRANCH).setGitDir(path(id).toFile()).call().use { git ->
            val commit = git.repository.newObjectInserter().use { inserter -> firstCommit(inserter).also { inserter.flush() } }
            val update = git.repository.updateRef(Constants.R_HEADS + DEFAULT_BRANCH).apply {
                setNewObjectId(commit)
                setExpectedOldObjectId(ObjectId.zeroId())
                disableRefLog()
            }.update()
            check(update == RefUpdate.Result.NEW) { "Could not create the default branch: $update" }
            commit.name
        }
    }

    private fun commit(inserter: ObjectInserter, message: String, entries: List<DirCacheEntry>): ObjectId {
        val index = DirCache.newInCore()
        index.builder().apply { entries.forEach(::add) }.finish()
        val author = PersonIdent("MEITREX", "noreply@meitrex.invalid")
        return inserter.insert(CommitBuilder().apply {
            setTreeId(index.writeTree(inserter))
            setAuthor(author)
            setCommitter(author)
            setMessage(message)
        })
    }

    fun head(id: UUID): String = open(id).use { it.resolve(Constants.HEAD).name }

    /** Text files of a commit below [paths]. Files over [maxFile] bytes and everything after [maxTotal] bytes are left out. */
    fun textFiles(id: UUID, sha: String, paths: List<String>, maxFile: Int, maxTotal: Int): Map<String, String> = open(id).use { repository ->
        var total = 0L
        buildMap {
            repository.forEachFile(sha) { walk ->
                if (!isBelow(walk.pathString, paths)) return@forEachFile
                val blob = repository.open(walk.getObjectId(0), Constants.OBJ_BLOB)
                if (blob.size > maxFile || total + blob.size > maxTotal) return@forEachFile
                val bytes = blob.getCachedBytes(maxFile)
                if (0.toByte() in bytes) return@forEachFile // Postgres and language models can do nothing with it
                total += blob.size
                put(walk.pathString, bytes.toString(Charsets.UTF_8))
            }
        }
    }

    /** Adds the files of a commit below [paths], except those below [without], to an archive. */
    fun export(id: UUID, sha: String, paths: List<String>, without: String?, prefix: String, target: ZipOutputStream) = open(id).use { repository ->
        repository.forEachFile(sha) { walk ->
            val path = walk.pathString
            if (!isBelow(path, paths) || (without != null && isBelow(path, listOf(without)))) return@forEachFile
            target.putNextEntry(ZipEntry(prefix + path))
            repository.open(walk.getObjectId(0), Constants.OBJ_BLOB).copyTo(target)
            target.closeEntry()
        }
    }

    /** Repositories and users that something works on. */
    private val busy: MutableSet<UUID> = ConcurrentHashMap.newKeySet()

    /** Runs [action], or returns false if something else works on one of [ids]. */
    fun exclusively(ids: Set<UUID>, action: () -> Unit): Boolean {
        val taken = ids.takeWhile(busy::add)
        try {
            if (taken.size < ids.size) return false
            action()
            return true
        } finally {
            busy.removeAll(taken.toSet())
        }
    }

    /**
     * Runs a push. JGit stores what it receives before anything can be checked. So if the push does not move the branch, the
     * new files are deleted again; they contain nothing that is referred to. Call this only within [exclusively].
     */
    fun receive(id: UUID, push: () -> Unit) {
        val packs = path(id).resolve("objects/pack")
        fun files() = packs.toFile().list().orEmpty().toSet()
        val before = files()
        val head = head(id)
        try {
            push()
        } finally {
            if (head(id) == head) (files() - before).forEach { packs.resolve(it).deleteIfExists() }
        }
    }

    fun sizeOnDisk(id: UUID): Long = Files.walk(path(id)).use { files -> files.filter { it.isRegularFile() }.mapToLong { it.fileSize() }.sum() }

    /** Packs the objects of many pushes together. Skipped while there is a push. */
    fun collectGarbage(id: UUID) {
        exclusively(setOf(id)) {
            open(id).use {
                // without these, large files take as much memory as there is, once for every processor
                it.config.setInt("pack", null, "threads", 1)
                it.config.setLong("pack", null, "windowMemory", 32L * 1024 * 1024)
                it.config.setInt("core", null, "bigFileThreshold", 5 * 1024 * 1024)
                Git(it).gc().call()
            }
        }
    }

    /** Returns whether nothing is left. Not if somebody works on the repository, or if the volume is missing. */
    fun delete(id: UUID): Boolean {
        if (!base.exists()) return false
        var isGone = false
        exclusively(setOf(id)) { isGone = path(id).toFile().deleteRecursively() }
        return isGone
    }

    private fun isBelow(path: String, parents: List<String>) = parents.any { it == "." || path == it || path.startsWith("$it/") }

    private inline fun Repository.forEachFile(sha: String, action: (TreeWalk) -> Unit) {
        RevWalk(this).use { revisions ->
            TreeWalk(this).use { walk ->
                walk.addTree(revisions.parseCommit(ObjectId.fromString(sha)).tree)
                walk.isRecursive = true
                while (walk.next()) {
                    if (walk.getFileMode(0).objectType == Constants.OBJ_BLOB && walk.getFileMode(0) != FileMode.SYMLINK) action(walk)
                }
            }
        }
    }
}
