# Decision criteria

The criteria the maintainer decides design rows by, highest first, each with why. A recommendation names the ones it rests on.

1. **The user's experience.** Pick by how users use the result: easy to understand, easy to use, and free of bugs. The work to build it counts least; list it as information, never as the reason for a pick. More machinery and reliance on internals do count, under "free of bugs".
2. **What the user learns holds everywhere.** A user learns how dbUnit works in a first kind of test, such as plain JUnit, and expects the same in the next, such as a Spring test or one that rolls back. dbUnit may adapt its mechanism unseen; it must not adapt what the user writes or sees. A difference that a framework forces fails loudly, with a message that names the fix.
3. **New layers change no released behaviour.** A feature built on top of the released API uses it and leaves it as it was. Behaviour that the feature needs and the released code lacks comes only through new paths. A bug in released code that the work exposes is a separate, older bug: mention it, and file an issue only when asked.
4. **A layer behaves as the API under it.** A convenience over an existing class does what that class does in the same scenario. Each capability beyond it needs a reason, because it is permanent once released.
5. **A likely misconfiguration fails.** It never passes silently and never falls back to another behaviour; the failure explains the cause and the fix. A check that needs no database runs before any database work.
6. **When in doubt, cut.** Unreleased API is free to change, released API is not. A feature can be added later without breaking anyone; removing it after a release breaks users. "Later is compatible" is not on its own a reason to ship a weaker design now.
7. **Losses against the last release.** A behaviour change counts as a loss only against the last release, never against unreleased code on a branch.
8. **Nothing carries between tests.** Each test is isolated; state that dbUnit applies to a shared object is put back when the test ends.
