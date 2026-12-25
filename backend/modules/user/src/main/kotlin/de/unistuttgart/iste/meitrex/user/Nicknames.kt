package de.unistuttgart.iste.meitrex.user

import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.Entity
import jakarta.persistence.Id
import jakarta.persistence.Table
import java.util.UUID

/** `user` is a reserved word in SQL, hence the quotes. */
internal const val SCHEMA = "`user`"

/** Exists only for users who have chosen a nickname. */
@Entity
@Table(name = "nickname", schema = SCHEMA)
class NicknameEntity(@Id override val id: UUID, var nickname: String) : WithId<UUID>

interface NicknameRepository : MeitrexRepository<NicknameEntity, UUID>
