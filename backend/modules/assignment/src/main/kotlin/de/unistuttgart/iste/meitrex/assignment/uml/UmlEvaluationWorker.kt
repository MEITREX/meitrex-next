package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.assignment.AssignmentProperties
import de.unistuttgart.iste.meitrex.contracts.ai.AiApi
import de.unistuttgart.iste.meitrex.platform.persistence.getOrThrow
import jakarta.annotation.PreDestroy
import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore

/** Takes solutions from the queue. The model is asked outside of transactions, because it may take minutes. */
@Component
class UmlEvaluationWorker(
    private val queue: UmlEvaluationQueue,
    private val evaluator: UmlEvaluator,
    private val solutions: UmlSolutionRepository,
    private val exercises: UmlExerciseRepository,
    private val grading: UmlGradingService,
    private val submissions: UmlSubmissionRepository,
    private val ai: AiApi,
    private val availability: UmlEvaluationAvailability,
    private val transaction: TransactionTemplate,
    properties: AssignmentProperties,
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val free = Semaphore(properties.uml.workers)
    private val running: MutableSet<UmlEvaluationClaim> = ConcurrentHashMap.newKeySet()

    @Volatile
    private var stopping = false

    @Scheduled(
        fixedDelayString = "\${meitrex.assignment.uml.poll-interval:2s}",
        initialDelayString = "\${meitrex.assignment.uml.poll-interval:2s}",
    )
    fun poll() {
        queue.renew(running)
        giveUpLost()
        while (!stopping && ai.enabled && free.tryAcquire()) {
            val claim = try {
                queue.claim()
            } catch (e: RuntimeException) {
                free.release()
                throw e
            }
            if (claim == null) {
                free.release()
                return
            }
            Thread.ofVirtual().name("uml-evaluation").start {
                try {
                    process(claim)
                } catch (e: RuntimeException) {
                    log.error("The evaluation of UML solution {} broke off; it is repeated after its lease", claim.solutionId, e)
                } finally {
                    free.release()
                }
            }
        }
    }

    /** Evaluates one waiting solution in this thread; false if there is none. */
    fun runNext(): Boolean {
        giveUpLost()
        if (!ai.enabled) return false
        process(queue.claim() ?: return false)
        return true
    }

    private fun giveUpLost() = transaction.executeWithoutResult { queue.giveUpLost().forEach(grading::notifyFailure) }

    private fun process(claim: UmlEvaluationClaim) {
        running += claim
        try {
            val evaluation = try {
                // the course may have switched AI off since the solution was submitted
                evaluator.evaluate(task(claim) ?: return queue.drop(claim))
            } catch (e: RuntimeException) {
                log.warn("The evaluation of UML solution {} failed", claim.solutionId, e)
                null
            }
            if (stopping) return
            transaction.executeWithoutResult {
                submissions.lockBySolution(claim.solutionId)
                if (evaluation != null) {
                    if (queue.finish(claim)) grading.applyEvaluation(claim.solutionId, evaluation)
                } else if (queue.fail(claim)) {
                    grading.notifyFailure(claim.solutionId)
                }
            }
        } finally {
            running -= claim
        }
    }

    private fun task(claim: UmlEvaluationClaim): UmlEvaluationTask? = transaction.execute {
        val solution = solutions.getOrThrow(claim.solutionId)
        val exercise = exercises.getOrThrow(solution.submission.exerciseId)
        if (!availability.isOn(exercise.courseId)) return@execute null
        UmlEvaluationTask(
            studentId = solution.submission.studentId,
            courseId = exercise.courseId,
            taskDescription = exercise.description,
            referenceSolution = exercise.tutorSolution,
            gradingRules = exercise.gradingRules,
            totalPoints = exercise.totalPoints,
            showSolution = exercise.showSolution,
            studentSolution = solution.diagram,
        )
    }

    /** Lets another replica go on at once instead of after the lease. */
    @PreDestroy
    fun stop() {
        stopping = true
        running.forEach(queue::release)
    }
}
