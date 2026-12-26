package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.platform.persistence.MeitrexRepository
import de.unistuttgart.iste.meitrex.platform.persistence.WithId
import jakarta.persistence.CascadeType
import jakarta.persistence.CollectionTable
import jakarta.persistence.Column
import jakarta.persistence.ElementCollection
import jakarta.persistence.Entity
import jakarta.persistence.EnumType
import jakarta.persistence.Enumerated
import jakarta.persistence.FetchType
import jakarta.persistence.GeneratedValue
import jakarta.persistence.GenerationType
import jakarta.persistence.Id
import jakarta.persistence.JoinColumn
import jakarta.persistence.ManyToOne
import jakarta.persistence.MapKeyColumn
import jakarta.persistence.OneToMany
import jakarta.persistence.OrderBy
import jakarta.persistence.Table
import org.hibernate.annotations.DynamicUpdate
import org.springframework.data.domain.Limit
import org.springframework.data.jpa.repository.Modifying
import org.springframework.data.jpa.repository.Query
import java.time.OffsetDateTime
import java.util.UUID

@Entity
@Table(schema = "media", name = "forum")
class ForumEntity(val courseId: UUID) : WithId<UUID> {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override var id: UUID? = null
}

enum class ThreadKind { QUESTION, INFO }

@Entity
@DynamicUpdate
@Table(schema = "media", name = "forum_thread")
class ThreadEntity(
    @ManyToOne(fetch = FetchType.LAZY)
    val forum: ForumEntity,
    @Enumerated(EnumType.STRING)
    val kind: ThreadKind,
    val title: String,
) : WithId<UUID> {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override var id: UUID? = null

    val createdAt: OffsetDateTime = OffsetDateTime.now()

    /** The question or information that opens the thread, followed by the replies. */
    @OneToMany(mappedBy = "thread", cascade = [CascadeType.ALL], orphanRemoval = true)
    @OrderBy("createdAt")
    var posts: MutableList<PostEntity> = mutableListOf()

    var selectedAnswerId: UUID? = null

    /** The content the thread is about, and the place in it. */
    var contentId: UUID? = null
    var timeStampSeconds: Int? = null
    var pageNumber: Int? = null

    val openingPost: PostEntity get() = posts.first { it.opening }
    val replies: List<PostEntity> get() = posts.filter { !it.opening }
}

@Entity
@DynamicUpdate // the author may be deleted meanwhile
@Table(schema = "media", name = "forum_post")
class PostEntity(
    @ManyToOne(fetch = FetchType.LAZY)
    val thread: ThreadEntity,
    val authorId: UUID,
    var content: String,
    val opening: Boolean = false,
    /** Set if the author is anonymous: the id others see instead of [authorId], the same within a thread. */
    val pseudonym: UUID? = null,
    /** The post of the same thread this one replies to; it may have been deleted since. */
    val referenceId: UUID? = null,
) : WithId<UUID> {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    override var id: UUID? = null

    val createdAt: OffsetDateTime = OffsetDateTime.now()
    var edited: Boolean = false

    /** True is a vote up, false a vote down. */
    @ElementCollection
    @CollectionTable(schema = "media", name = "forum_vote", joinColumns = [JoinColumn(name = "post_id")])
    @MapKeyColumn(name = "user_id")
    @Column(name = "up")
    var votes: MutableMap<UUID, Boolean> = mutableMapOf()

    val score: Int get() = votes.values.sumOf { up -> if (up) 1L else -1L }.toInt()
}

interface ForumRepository : MeitrexRepository<ForumEntity, UUID> {
    fun findByCourseId(courseId: UUID): ForumEntity?

    @Modifying
    @Query("insert into media.forum (id, course_id) values (gen_random_uuid(), :courseId) on conflict (course_id) do nothing", nativeQuery = true)
    fun createIfAbsent(courseId: UUID): Int

    /** With all threads and posts. */
    @Modifying
    @Query("delete from media.forum where course_id = :courseId", nativeQuery = true)
    fun deleteByCourseId(courseId: UUID): Int
}

interface ThreadRepository : MeitrexRepository<ThreadEntity, UUID> {
    fun findAllByForumIdOrderByCreatedAt(forumId: UUID): List<ThreadEntity>

    @Query("select t from ThreadEntity t join fetch t.forum where t.contentId = :contentId order by t.createdAt")
    fun findAllByContentId(contentId: UUID): List<ThreadEntity>

    @Query("select t from ThreadEntity t join fetch t.forum f where f.courseId = :courseId and t.kind = QUESTION and t.selectedAnswerId is null")
    fun findOpenQuestions(courseId: UUID): List<ThreadEntity>

    @Modifying
    @Query("update ThreadEntity t set t.contentId = null, t.pageNumber = null, t.timeStampSeconds = null where t.contentId in :contentIds")
    fun forgetContents(contentIds: Collection<UUID>): Int
}

/** Posts, all or those of one course. */
private const val POSTS_OF_COURSE = """(select p.id from media.forum_post p join media.forum_thread t on t.id = p.thread_id join media.forum f on f.id = t.forum_id
    where cast(:courseId as uuid) is null or f.course_id = cast(:courseId as uuid))"""

interface PostContent {
    val id: UUID
    val content: String
}

interface PostRepository : MeitrexRepository<PostEntity, UUID> {
    @Query("select id from media.forum_post where id = :id for update", nativeQuery = true)
    fun lock(id: UUID): UUID?

    /** Also without the pseudonym, which would show which anonymous posts are by the same person. */
    @Modifying
    @Query("update media.forum_post set author_id = :newAuthorId, pseudonym = null where author_id = :authorId and id in $POSTS_OF_COURSE", nativeQuery = true)
    fun handOver(authorId: UUID, newAuthorId: UUID, courseId: UUID?)

    @Modifying
    @Query("delete from media.forum_vote where user_id = :userId and post_id in $POSTS_OF_COURSE", nativeQuery = true)
    fun forgetVotes(userId: UUID, courseId: UUID?)

    @Modifying
    @Query("delete from media.forum_notice where user_id = :userId and post_id in $POSTS_OF_COURSE", nativeQuery = true)
    fun forgetNotices(userId: UUID, courseId: UUID?)

    @Query("select id, content from media.forum_post where content ilike '%' || :text || '%' and id in $POSTS_OF_COURSE order by id for update", nativeQuery = true)
    fun lockAllContaining(text: String, courseId: UUID?): List<PostContent>

    @Modifying
    @Query("update media.forum_post set content = :content where id = :id", nativeQuery = true)
    fun setContent(id: UUID, content: String)

    @Modifying
    @Query("delete from media.forum_vote where post_id = :postId and user_id = :userId and up = :up", nativeQuery = true)
    fun takeBackVote(postId: UUID, userId: UUID, up: Boolean): Int

    @Modifying
    @Query(
        "insert into media.forum_vote (post_id, user_id, up) values (:postId, :userId, :up) on conflict (post_id, user_id) do update set up = excluded.up",
        nativeQuery = true,
    )
    fun vote(postId: UUID, userId: UUID, up: Boolean): Int

    /** Who has written there under their own name. */
    @Query("select distinct p.authorId from PostEntity p where p.thread.forum.courseId = :courseId and p.pseudonym is null")
    fun findNamedAuthors(courseId: UUID): List<UUID>

    @Query("select p from PostEntity p join fetch p.thread t join fetch t.forum f where f.courseId = :courseId order by p.createdAt desc")
    fun findLatest(courseId: UUID, limit: Limit): List<PostEntity>

    @Query("select p from PostEntity p join fetch p.thread t join fetch t.forum where p.authorId = :authorId order by p.createdAt desc")
    fun findAllByAuthor(authorId: UUID): List<PostEntity>
}
