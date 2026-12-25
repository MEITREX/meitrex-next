package de.unistuttgart.iste.meitrex.programming.exercise

import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import org.springframework.stereotype.Component
import java.net.URLEncoder

const val GIT_USER = "git"

@Component
class CloneUrls(private val properties: ProgrammingProperties) {
    private val base = properties.publicUrl.trimEnd('/')

    fun of(exerciseKey: String, slug: String) = "$base/git/$exerciseKey/$slug.git"

    fun withUser(url: String) = url.replaceFirst("://", "://$GIT_USER@")

    /**
     * Link that opens a repository in EduIDE. The token travels in the fragment, which browsers do not send to servers. EduIDE
     * accepts it only if `gitUriAllowCredentials` is on for the template; see section 9 of docs/design/programming-exercises.md.
     */
    fun ide(eduideTemplate: String, title: String, cloneUrl: String, token: String): String {
        val gitUri = cloneUrl.replaceFirst("://", "://$GIT_USER:$token@")
        return properties.eduide.url.trimEnd('/') + "/?appDef=${encode(eduideTemplate)}&title=${encode(title.take(200))}" +
            "&persistence=${encode(properties.eduide.persistence)}#gitUri=${encode(gitUri)}"
    }

    private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
}
