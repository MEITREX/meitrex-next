# Events

With an event a module says that something has happened. Others react to it on their own, and the module does not know who
they are. Which events exist, and who listens, is in the [reference](../reference/events.md).

## Event or call?

| Situation | Use |
|---|---|
| The caller needs a result | Call an `XxxApi` |
| Both changes must succeed or fail together | Call an `XxxApi`, it joins the transaction |
| Others may react, nobody waits for them | Event |

## Publish

```kotlin
events.publish(ContentChangeEvent(listOf(contentId), CrudOperation.DELETE))
```

`events` is the bean `DomainEvents`. The event is stored in the transaction that changes the data. If the transaction fails,
nobody hears of the event. If the process dies right after the commit, the event is still there.

## Listen

```kotlin
@Component
class ContentListener(private val sets: FlashcardSetRepository) {
    @ApplicationModuleListener
    fun on(event: ContentChangeEvent) {
        if (event.operation == CrudOperation.DELETE) sets.deleteByIds(event.contentIds)
    }
}
```

A listener runs after the commit, in a thread and a transaction of its own.

**It can run twice for the same event.** Write it so that the second time changes nothing:

- Deleting and setting a value are safe by nature.
- For adding something up, remember what was counted. `GamificationListener` stores a key for each event in the same
  transaction and stops if the key exists.
- For creating a row, use a key made from the event and `on conflict do nothing`.

**Events can arrive in another order than they were published**, because a failed one is repeated later. Read the current
state instead of relying on what the event says about it, and expect objects to be gone already.

## When a listener fails

The core calls the listener again after 10 seconds, then after waits that grow up to an hour, for about a day. After that the
event keeps the status `ABANDONED`. Operators find it as described in
[Watching it run](../operations/kubernetes.md#watching-it-run). An event is deleted once every listener is done.

This has consequences for your code:

- Throw if something is wrong that may heal, such as a service that does not answer. The repetition is free.
- Don't throw if something can never succeed, such as an object that was deleted meanwhile. Return instead.
- Don't do slow work in a listener. Put a job into a table and let a worker do it, as the module `ai` does with files.

## Add an event

1. Add a data class that implements `DomainEvent` to `Events.kt` in `backend/contracts`. Put ids into it, not whole objects,
   and describe in its comment when it is published.
2. Publish it in the module where the change happens.
3. Test both sides in their modules. In a test of a module `PublishedEvents` records what was published. To test a listener,
   publish the event twice and compare.

Events are stored as JSON. Between two versions of the platform, old events may still wait in the database, so give a new
field a default value.

## Not events

The browser learns of changes through GraphQL subscriptions, not through these events. A notification for a person is a
`NotificationEvent`, which the module `notification` stores and delivers. [notification](modules/notification.md) says how to send and
withdraw one.
