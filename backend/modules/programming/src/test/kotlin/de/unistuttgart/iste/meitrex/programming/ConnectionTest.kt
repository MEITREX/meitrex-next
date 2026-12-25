package de.unistuttgart.iste.meitrex.programming

import com.ninjasquad.springmockk.MockkSpyBean
import de.unistuttgart.iste.meitrex.programming.git.GitStorage
import io.mockk.every
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList

/** Copying repositories takes time: if it held a database connection, many students who start at once would use them all up. */
class ConnectionTest : ProgrammingTest() {
    @MockkSpyBean
    lateinit var spiedStorage: GitStorage

    @Test
    fun `git work holds no database connection`() {
        val inTransaction = CopyOnWriteArrayList<String>()
        fun note(name: String) {
            if (TransactionSynchronizationManager.isActualTransactionActive()) inTransaction += name
        }
        every { spiedStorage.create(any(), any(), any()) } answers { note("create"); callOriginal() }
        every { spiedStorage.createFrom(any(), any(), any(), any()) } answers { note("createFrom"); callOriginal() }
        every { spiedStorage.textFiles(any(), any(), any(), any(), any()) } answers { note("textFiles"); callOriginal() }
        every { spiedStorage.head(any()) } answers { note("head"); callOriginal() }

        val exercise = readyExercise()
        val started = List(4) { CompletableFuture.supplyAsync { start(exercise) } }.map { it.get() }.distinct()
        assertThat(started).describedAs("clicks at the same time give one repository").hasSize(1)
        val git = Git.clone(url(started.single().repository, token(started.single().repository)))
        git.commit("src/a" to "1")
        assertThat(git.push().exitCode).isZero()
        api.asUser(student).document("""mutation { requestProgrammingBuild(repositoryId: "${started.single().repository}") { id } }""").executeAndVerify()
        assertThat(inTransaction).isEmpty()
        val students = spiedStorage.open(started.single().repository).use { it.directory.toPath().parent.parent }.toFile().walk().count { it.name.endsWith(".git") }
        assertThat(students).describedAs("copies of the clicks that came too late are removed").isEqualTo(jdbc.sql("select count(*) from programming.repository").query(Int::class.java).single())
    }
}
