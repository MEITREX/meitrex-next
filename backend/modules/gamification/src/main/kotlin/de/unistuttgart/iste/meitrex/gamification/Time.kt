package de.unistuttgart.iste.meitrex.gamification

import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneId

/**
 * Days, weeks and refresh hours follow the clock of the server, for all users alike. Times from the database come in UTC,
 * so they have to be converted before their date or hour means anything.
 */
fun OffsetDateTime.onServerClock(): LocalDateTime = atZoneSameInstant(ZoneId.systemDefault()).toLocalDateTime()
