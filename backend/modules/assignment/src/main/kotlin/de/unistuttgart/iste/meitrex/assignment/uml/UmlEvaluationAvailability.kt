package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.contracts.ai.AiApi
import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.springframework.stereotype.Component
import java.util.UUID

@Component
class UmlEvaluationAvailability(private val ai: AiApi, private val settings: SettingsService) {
    /** The AI module only tells whether AI is on for the installation; each course can switch it off with this setting. */
    private val courseSwitch = settings.all.find { it.key == "ai.enabled" } as? BooleanSetting

    fun isOn(courseId: UUID): Boolean = ai.enabled && (courseSwitch == null || settings.get(courseSwitch, courseId))
}
