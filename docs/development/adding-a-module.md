# Add a module

A module is worth it for a feature area with data of its own that others don't need to know. If the new code constantly asks one
existing module for its data, it belongs into that module.

These steps create the module `survey`.

1. **Project.** Add `"survey"` to the list in `backend/settings.gradle.kts`. Create `backend/modules/survey/build.gradle.kts`:

   ```kotlin
   plugins { id("meitrex.module") }
   ```

   The plugin brings Spring, the platform and the test tools. `:app` picks up all modules by itself, and so do the tests on
   GitHub.

2. **Package.** Everything is in `de.unistuttgart.iste.meitrex.survey`. A module needs no registration, Spring finds its beans.

3. **Schema.** Put the GraphQL files into `backend/schema/src/main/resources/graphql/survey/`.

4. **Database.** Take the next free number and create `src/main/resources/db/migration/V14_001__survey.sql`. Start with
   `create schema if not exists survey;`. Add the number to rule 7 in [Backend](backend.md#rules).
   `./gradlew :modules:survey:generateDdl` prints what Hibernate expects from your entities.

5. **Tests.** Add an application for the tests, in the same package below `src/test/kotlin`:

   ```kotlin
   @SpringBootApplication
   class TestApplication
   ```

   Then write tests with `@ModuleTest`, see [Testing](testing.md#module-tests).

6. **Contract.** Only if other modules have to call it: an interface `SurveyApi` in `backend/contracts`, in a package of its own. Keep it
   small, and offer functions for many ids at once where a list can need them.

7. **Deletion.** Listen to the events that end the life of your data, see [Deletion](deletion.md).

8. **Settings.** If the feature can be off, add a [setting](adding-a-feature.md#a-setting) `survey.enabled`.

9. **Documentation.** Add a page to `docs/development/modules/` and to the table in [Modules](modules/index.md). The reference needs a
   title for the new area in `docs/.vitepress/reference/graphql.ts`, and one in `settings.ts` or `configuration.ts` if the module has
   settings or properties. The build of the documentation says what is missing.

10. **Frontend.** Run `pnpm merge-schema`, then add pages as described in [Frontend](frontend.md).

`ModuleBoundariesTest` makes sure that nothing in the module uses another one, and `AccessScenario` that all of its operations
have been looked at.
