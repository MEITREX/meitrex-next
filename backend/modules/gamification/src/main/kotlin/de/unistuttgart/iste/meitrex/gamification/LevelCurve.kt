package de.unistuttgart.iste.meitrex.gamification

import kotlin.math.log10

/** How many experience points a level takes. Each level takes a little more than the one before. */
class LevelCurve(private val maxLevel: Int, weight: Double) {
    private val thresholds = (1..maxLevel).runningFold(0.0) { sum, level -> sum + weight * log10(level / 2.0 + 1) }

    fun threshold(level: Int): Double = thresholds[level]

    fun level(xp: Int): Int = thresholds.indexOfLast { xp >= it }

    /** 0 on the highest level. */
    fun missingToNextLevel(xp: Int): Double = level(xp).let { if (it == maxLevel) 0.0 else thresholds[it + 1] - xp }
}
