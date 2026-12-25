package de.unistuttgart.iste.meitrex.skilllevel

import kotlin.math.abs
import kotlin.math.exp

/** An estimate that gets surer with every answer: the difficulty of an item, or the ability of a user in one respect. */
interface Rating {
    var rating: Float
    var attempts: Int
}

/**
 * M-Elo, a rating system for items that need several abilities at once: an answer moves the difficulty of the item one
 * way and every ability involved the other way, by how much the answer differs from what was predicted.
 */
object MElo {
    private const val ALPHA = 0.05f
    private const val BETA = 1f

    /** Updates all ratings for one answer and returns how likely a correct one was before. */
    fun rate(difficulty: Rating, abilities: List<Rating>, correct: Boolean): Float {
        val response = if (correct) 1f else 0f
        val itemDifficulty = difficulty.rating
        val prediction = predict(itemDifficulty, abilities)
        val share = shareOfEachAbility(prediction, response, itemDifficulty, abilities)

        difficulty.moveBy(uncertainty(difficulty.attempts) * (prediction - response))
        abilities.forEach { it.moveBy(share * uncertainty(it.attempts) * (response - sigmoid(it.rating - itemDifficulty))) }
        return prediction
    }

    /** How well a user masters a skill on one of Bloom's levels, from 0 to 1. */
    fun level(skill: Rating, bloomLevel: Rating): Float = sigmoid(0.5f * skill.rating + 0.5f * bloomLevel.rating)

    private fun predict(difficulty: Float, abilities: List<Rating>): Float {
        val weight = 1 / abilities.size.toFloat()
        return sigmoid(abilities.fold(0f) { sum, ability -> sum + ability.rating * weight } - difficulty)
    }

    private fun shareOfEachAbility(prediction: Float, response: Float, difficulty: Float, abilities: List<Rating>): Float {
        val weight = 1 / abilities.size.toFloat()
        val sum = abilities.fold(0f) { sum, ability -> sum + abs(response - sigmoid(ability.rating - difficulty) * weight) }
        // the sum is 0 only for a single ability whose prediction was rounded to a certainty; its share is 1
        return if (sum == 0f) 1f else abs(prediction - response) / sum
    }

    private fun Rating.moveBy(difference: Float) {
        rating += difference
        attempts++
    }

    private fun uncertainty(attempts: Int) = BETA / (1 + ALPHA * attempts)

    private fun sigmoid(x: Float): Float = (1 / (1 + exp(-x.toDouble()))).toFloat()
}
