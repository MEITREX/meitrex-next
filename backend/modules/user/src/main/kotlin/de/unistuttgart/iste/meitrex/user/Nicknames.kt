package de.unistuttgart.iste.meitrex.user

import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import org.springframework.data.jpa.repository.Query
import java.lang.Character.UnicodeScript
import java.text.Normalizer
import java.util.UUID

/** `user` is a reserved word in SQL, hence the quotes. */
internal const val SCHEMA = "`user`"

/** Exists only for users who have chosen a nickname. [look] is [lookOf] the nickname, and unique. */
@Entity
@Table(name = "nickname", schema = SCHEMA)
class NicknameEntity(@Id override val id: UUID, var nickname: String, var look: String = lookOf(nickname)) : WithId<UUID>

interface NicknameRepository : MeitrexRepository<NicknameEntity, UUID> {
    @Query("select n from NicknameEntity n where n.look = :look and n.id <> :userId")
    fun findOfOthers(look: String, userId: UUID): NicknameEntity?
}

/**
 * The same for names that people cannot tell apart, or hardly: "Аnna" with a Cyrillic letter, "ANNA" and "anna", "Bil1" and
 * "Bill". Only for comparing. Based on Unicode's list of confusables (UTS 39), as far as names can contain them, see [SCRIPTS].
 */
fun lookOf(name: String): String = inLatinLetters(name)
    .replace('0', 'o').replace(Regex("[l1|]"), "i").replace("rn", "m").replace("vv", "w")

/** With the Latin letter in place of every other one that looks like it, in small letters. This is how user names are written. */
fun inLatinLetters(name: String): String = buildString {
    Normalizer.normalize(name, Normalizer.Form.NFKC).codePoints().forEach { char ->
        val digit = Character.digit(char, 10)
        if (digit >= 0) append(digit) else appendCodePoint(LOOK_ALIKES[char] ?: char)
    }
}.lowercase()

/**
 * Those in use today, after Unicode's list of recommended scripts (UAX 31). Others, such as Cherokee or Coptic, have many more
 * letters that look Latin.
 */
val SCRIPTS = setOf(
    UnicodeScript.COMMON, UnicodeScript.INHERITED, UnicodeScript.LATIN, UnicodeScript.GREEK, UnicodeScript.CYRILLIC, UnicodeScript.ARMENIAN,
    UnicodeScript.HEBREW, UnicodeScript.ARABIC, UnicodeScript.THAANA, UnicodeScript.DEVANAGARI, UnicodeScript.BENGALI, UnicodeScript.GURMUKHI,
    UnicodeScript.GUJARATI, UnicodeScript.ORIYA, UnicodeScript.TAMIL, UnicodeScript.TELUGU, UnicodeScript.KANNADA, UnicodeScript.MALAYALAM,
    UnicodeScript.SINHALA, UnicodeScript.THAI, UnicodeScript.LAO, UnicodeScript.TIBETAN, UnicodeScript.MYANMAR, UnicodeScript.GEORGIAN,
    UnicodeScript.HANGUL, UnicodeScript.ETHIOPIC, UnicodeScript.KHMER, UnicodeScript.HIRAGANA, UnicodeScript.KATAKANA, UnicodeScript.BOPOMOFO,
    UnicodeScript.HAN,
)

private val LOOK_ALIKES: Map<Int, Int> = listOf(
    // Latin letters of phonetics and other languages
    "ɑᴀʙᴄᴅɗᴇɛəꜰɡɢʜıɪɩᴊȷᴋʟƖᴍɴᴏᴘʀꜱᴛᴜʋᴠᴡʏᴢƽ" to "aabcddeeefgghiiijjklimnoprstuvvwyzs",
    // Greek
    "ΑΒΕΖΗΙΚΜΝΟΡΤΥΧϹϺ" to "ABEZHIKMNOPTYXCM",
    "αβγεηικνοπρστυχωϲϳ" to "abyenikvonpotuxwcj",
    // Cyrillic
    "АВЕЅІЈКМНОРСТУҮХԌҺԚԜӀЬГ" to "ABESIJKMHOPCTYYXGHQWIBR",
    "авеѕіјкмнопрстуүхԍһԁԛԝӏьг" to "abesijkmhonpctyyxghdqwibr",
    // Armenian
    "ՕՍԼՏՈ" to "OULSN",
    "օսհոցզյքեվ" to "ouhngqjpey",
    // punctuation
    "‐‑‒–—―−ー·•‘’‛ʼʻʹ´`′‚" to "--------..''''''''',",
).flatMap { (from, to) -> from.map(Char::code).zip(to.map(Char::code)).also { check(from.length == to.length) } }.toMap()
