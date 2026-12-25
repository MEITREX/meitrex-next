package de.unistuttgart.iste.meitrex.programming.git

import de.unistuttgart.iste.meitrex.generated.dto.ProgrammingRepositoryKind
import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import de.unistuttgart.iste.meitrex.programming.exercise.PushService
import de.unistuttgart.iste.meitrex.programming.persistence.ParticipationRepository
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.FileMode
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.PostReceiveHook
import org.eclipse.jgit.transport.PreReceiveHook
import org.eclipse.jgit.transport.ReceiveCommand
import org.eclipse.jgit.transport.ReceivePack
import org.eclipse.jgit.treewalk.TreeWalk
import org.springframework.stereotype.Component

private const val MIB = 1024L * 1024
private const val MAX_FILE = 10 * MIB
private const val MAX_ENTRIES = 20_000
private const val MAX_DEPTH = 100
private const val MAX_PACK = 100 * MIB
private const val MAX_STAFF_REPOSITORY = 1024 * MIB

/** Limits of a push, and what happens before and after it is accepted. */
@Component
class PushChecks(
    private val properties: ProgrammingProperties,
    private val storage: GitStorage,
    private val pushes: PushService,
    private val participations: ParticipationRepository,
) {
    /** Bytes that the push may still add. A student has one allowance for all repositories. */
    fun room(access: GitDecision.Allowed): Long =
        if (access.repository.kind == ProgrammingRepositoryKind.STUDENT) {
            properties.studentQuotaMb * MIB - participations.findByUserId(access.userId).sumOf { storage.sizeOnDisk(it.repositoryId) }
        } else {
            MAX_STAFF_REPOSITORY - storage.sizeOnDisk(access.repository.id)
        }

    /** [room] must be positive: JGit takes 0 as no limit. */
    fun configure(pack: ReceivePack, access: GitDecision.Allowed, room: Long): ReceivePack = pack.apply {
        setMaxPackSizeLimit(minOf(MAX_PACK, room))
        setMaxObjectSizeLimit(20 * MIB)
        setMaxCommandBytes(16 * 1024)
        isAllowDeletes = false
        isAllowNonFastForwards = false
        isAtomic = true
        preReceiveHook = PreReceiveHook { _, commands ->
            refusal(pack, access)?.let { reason -> commands.forEach { it.setResult(ReceiveCommand.Result.REJECTED_OTHER_REASON, reason) } }
        }
        postReceiveHook = PostReceiveHook { _, commands ->
            commands.singleOrNull { it.result == ReceiveCommand.Result.OK }?.let { pack.sendMessage(pushes.accepted(access, it.newId.name)) }
        }
    }

    private fun refusal(pack: ReceivePack, access: GitDecision.Allowed): String? {
        val command = pack.allCommands.singleOrNull() ?: return "Push one branch at a time."
        if (command.refName != Constants.R_HEADS + DEFAULT_BRANCH) return "Only the branch $DEFAULT_BRANCH can be pushed."
        if (command.type == ReceiveCommand.Type.DELETE) return "The branch cannot be deleted."
        // the push may have started before the due date and ended after it
        pushes.refusal(access)?.let { return it }
        return refusalOfFiles(pack.repository, command, access.repository.kind)
    }

    /**
     * Looks at every path of the pushed commit. Walks directory by directory, because a small tree can refer to the same
     * directory many times and unfold into millions of paths.
     *
     * Adapted from `LocalVCPrePushHook` of Artemis, Copyright (c) 2026 TUM Applied Education Technologies, MIT License;
     * the licence text is in the ACKNOWLEDGEMENTS file.
     */
    private fun refusalOfFiles(repository: Repository, command: ReceiveCommand, kind: ProgrammingRepositoryKind): String? =
        repository.newObjectReader().use { reader ->
            val walk = TreeWalk(reader)
            walk.addTree(RevWalk(reader).parseCommit(command.newId).tree)
            val maxTotal = if (kind == ProgrammingRepositoryKind.STUDENT) 200 * MIB else 500 * MIB
            var entries = 0
            var total = 0L
            while (walk.next()) {
                if (++entries > MAX_ENTRIES || walk.depth > MAX_DEPTH) return "The repository has too many files or directories."
                val path = walk.pathString
                if (kind == ProgrammingRepositoryKind.TESTS && path == "assignment") {
                    return "\"assignment\" is where the student's files go during a build. Rename this file or directory."
                }
                if (path.any { it.isISOControl() }) return "A file name contains control characters."
                when (walk.getFileMode(0)) {
                    FileMode.TREE -> walk.enterSubtree()
                    FileMode.SYMLINK -> return "Symbolic links are not allowed: $path"
                    FileMode.GITLINK -> return "Submodules are not allowed: $path"
                    else -> {
                        val size = reader.getObjectSize(walk.getObjectId(0), Constants.OBJ_BLOB)
                        if (size > MAX_FILE) return "$path is larger than ${MAX_FILE / MIB} MiB."
                        total += size
                        if (total > maxTotal) return "The files are larger than ${maxTotal / MIB} MiB together."
                    }
                }
            }
            null
        }
}
