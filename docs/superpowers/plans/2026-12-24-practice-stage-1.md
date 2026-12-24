# Practice, Stage 1 Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A daily 20-question review on the web app that remembers what each person knows, with PIN-protected switching between children, a Progress page, and solo Find the Verse.

**Architecture:** The rules (levels, choosing a session, streak, progress) are pure Kotlin in `:generation`. The server builds questions from the study text and the bank, chooses each session, and stores results against the existing `people` records. The web app checks each answer itself and reports it. A child's device holds a token that only practice endpoints accept.

**Tech Stack:** Kotlin 2.4 multiplatform, Ktor 3.3.1, Exposed, Flyway, Postgres, Kotlin/JS DOM with Bootstrap 5.

**Spec:** `docs/superpowers/specs/2026-12-24-practice-and-games-design.md`

## Global Constraints

- Web only. No changes to the Android app beyond what shared types force.
- Order of importance everywhere: headings, what happens, details, fill in the blank.
- 20 questions a day, up to 15 due. Levels 0–5, returning after 1, 2, 5, 10 and 21 days. Strong is level 3 or higher.
- Days run on `TBB_ZONE` (Central). Rules take a day as an `Int` epoch day and never read a clock.
- ESV text stays server-side: at most 20 verses per response, signed-in callers only, nothing copied into git.
- Chapters come from `StudySet.chapterRefs`, never `1..n`.
- Everything is off until the season's practice setting says otherwise. Administrator accounts bypass it.
- Existing quizzes, pages and links do not change.
- No test may be skipped or weakened. Tests use invented text, not ESV.
- No attribution to Claude in commits, code or pull requests. Never push to `main`.
- Package roots: server `net.markdrew.biblebowl.server`, shared types `net.markdrew.biblebowl.api`, rules `net.markdrew.biblebowl.generation.review`, web `net.markdrew.biblebowl.web`.

## Review Focus

1. **A coach removes a practicing child from a roster.** Today that deletes a person with no other registration. Their practice must survive. (Task 4)
2. **A phone loses its connection and sends the same answer twice.** It counts once, in memory and in the totals. (Task 7)
3. **A review started before midnight and finished after.** It finishes normally and counts for the day it began. (Task 7)
4. **Someone has studied only one short chapter.** A short or empty review still completes, and wrong choices still appear. (Tasks 5, 7)
5. **A child's device after the parent deletes the account or removes the child.** It is refused and returns to the sign-in page, not an error loop. (Tasks 6, 10)

## Pull requests

Each is mergeable alone, because practice stays off. **PR A:** Task 1. **PR B:** Tasks 2–4. **PR C:** Tasks 5–9. **PR D:** Tasks 10–13. **PR E:** Task 14, which can be done any time after Task 5.

Not in this plan: any screen for question totals. They are only collected, as the spec says.

Before merging PR B, Mark resets the staging database branch from production (`docs/staging.md`), because merging runs the migration there.

---

### Task 1: Quotations that appear only once

Fixes the printed Round 1 test and supplies Find the Verse.

**Files:**
- Create: `core/src/jvmMain/kotlin/net/markdrew/biblebowl/generate/practice/UniqueQuotations.kt`
- Modify: `core/src/jvmMain/kotlin/net/markdrew/biblebowl/generate/practice/Round1FindTheVerse.kt`
- Modify: `core/src/commonMain/kotlin/net/markdrew/biblebowl/generate/LayoutRevisions.kt` (`FIND_THE_VERSE` 3 → 4)
- Modify: `.agents/AGENTS.md` (the `LocationQuestion` rule)
- Test: `core/src/jvmTest/kotlin/net/markdrew/biblebowl/generate/practice/UniqueQuotationsTest.kt`, `PracticeGeneratorsTest.kt`

**Interfaces:**
- Produces: `data class Quotation(val range: IntRange, val text: String, val verse: VerseRef)`; `fun uniqueQuotations(studyData: StudyData, minCharLength: Int = 15): List<Quotation>`, in text order. `text` is whitespace-normalized with unmatched quote marks removed.

- [ ] **Step 1: Write the failing tests** in `UniqueQuotationsTest`, each with a small `Passage` fixture built like `genesisChapters` in `PracticeGeneratorsTest`:
  - `keepsAQuotationThatAppearsOnce`
  - `dropsAQuotationRepeatedInAnotherVerse`: neither occurrence is returned.
  - `dropsAQuotationFoundInsideALongerVerse`: verse 1 is `He went up to the city.` and verse 2 contains `and he went up to the city with them`.
  - `ignoresCaseLineBreaksAndPunctuationWhenComparing`: `The word went out.` and `the word\n went out,` count as the same.
  - `matchesWholeWordsOnly`: `he saw the ark there` is not a repeat of `he saw the arks there`.
  - `keepsTheFifteenCharacterMinimum`
- [ ] **Step 2: Run** `./gradlew :core:jvmTest --tests '*UniqueQuotationsTest'`. Expected: compile failure, `uniqueQuotations` unresolved.
- [ ] **Step 3: Implement `uniqueQuotations`.** Candidates are `studyData.oneVerseSentParts` entries of at least `minCharLength`. Compare on words: lowercase, treat ’ as ', replace every other non-letter, non-digit character with a space, collapse spaces, and pad both ends with one space. Keep a candidate when its padded words occur exactly once in the whole text's padded words, counting overlapping matches.
- [ ] **Step 4: Run it again.** Expected: PASS.
- [ ] **Step 5: Change the Round 1 test.** Replace `findTheVerseKeyNamesEveryVerseARepeatedClueOccursIn` with `findTheVerseNeverAsksARepeatedClue`: same fixture, asserting the repeated sentence appears 0 times and `ANSWER KEY` is still present. Run it. Expected: FAIL, count is 1.
- [ ] **Step 6: Use `uniqueQuotations` in `findTheVerseTypst`.** Keep the covered-chapters filter, shuffle and count. Remove the "or" handling in the key, since each clue now has one verse. Bump the revision and extend its comment.
- [ ] **Step 7: Update AGENTS.md.** Take R1 out of the rule's coverage and add: "Exception: Find the Verse, printed (R1) and in practice, leaves out any quotation whose wording appears more than once in the set (`uniqueQuotations`)."
- [ ] **Step 8: Run** `./gradlew :core:jvmTest :server:test`. Expected: PASS.
- [ ] **Step 9: Commit** "Round 1: leave out quotations that appear more than once".

### Task 2: The review rules

**Files:**
- Create in `shared-api/src/commonMain/kotlin/net/markdrew/biblebowl/api/`: `PracticeKind.kt`
- Create in `generation/src/commonMain/kotlin/net/markdrew/biblebowl/generation/review/`: `Memory.kt`, `ChooseReview.kt`, `Streak.kt`, `ChapterProgress.kt`
- Test: matching files under `generation/src/commonTest/kotlin/net/markdrew/biblebowl/generation/review/`

**Interfaces (produces):**

```kotlin
/** Declared in learning order. target = strong items a chapter needs; null = all of them. */
@Serializable
enum class PracticeKind(val label: String, val weight: Int, val target: Int?) {
    HEADING("Headings", 40, null), WHAT_HAPPENS("What happens", 30, null),
    DETAIL("Details", 20, 10), FILL_BLANK("Fill in the blank", 10, 5),
}

data class MemoryState(val level: Int, val dueDay: Int) { val isStrong: Boolean }  // level >= 3
fun MemoryState?.afterAnswer(correct: Boolean, today: Int): MemoryState            // null = never answered

data class ReviewItem(val key: String, val kind: PracticeKind, val chapters: List<ChapterRef>)
fun chooseReview(items: List<ReviewItem>, memory: Map<String, MemoryState>, through: ChapterRef,
                 today: Int, random: Random, count: Int = 20, maxDue: Int = 15): List<ReviewItem>
fun chooseChapterPractice(items: List<ReviewItem>, memory: Map<String, MemoryState>, chapter: ChapterRef,
                          today: Int, random: Random, count: Int = 20): List<ReviewItem>

fun practiceStreak(practicedDays: Set<Int>, today: Int): Int

data class KindProgress(val kind: PracticeKind, val strong: Int, val needed: Int)
data class ChapterProgress(val chapter: ChapterRef, val percent: Int, val kinds: List<KindProgress>)
fun chapterProgress(chapter: ChapterRef, items: List<ReviewItem>, memory: Map<String, MemoryState>): ChapterProgress
```

- [ ] **Step 1: Write `MemoryTest`.** With today = 100:

| Before | Answer | After |
|---|---|---|
| none | right | level 1, due 101 |
| none | wrong | level 0, due 101 |
| level 1, due 100 | right | level 2, due 102 |
| level 2, due 100 | right | level 3, due 105 |
| level 3, due 90 | right | level 4, due 110 |
| level 4, due 100 | right | level 5, due 121 |
| level 5, due 100 | right | level 5, due 121 |
| level 3, due 104 | right | unchanged |
| level 5, due 110 | wrong | level 0, due 101 |

- [ ] **Step 2: Run** `./gradlew :generation:jvmTest --tests '*review*'`. Expected: compile failure. **Implement `Memory.kt`. Run.** Expected: PASS.
- [ ] **Step 3: Write `ChooseReviewTest`:**
  - `takesFifteenDueAndFiveNew` with 30 due and 30 new.
  - `weakestDueComeFirst`: with 20 due at mixed levels, the 15 chosen are the lowest levels, ties broken by earliest due day.
  - `newItemsFillInWhenLittleIsDue`: 3 due and 40 new gives 3 and 17. `dueItemsFillInWhenLittleIsNew`: 40 due and 2 new gives 18 and 2.
  - `newItemsFollowTheLearningOrder`: chapters 1–3 studied, nothing seen. All headings are chosen before any what-happens, chapter 3's first.
  - `detailsStopAtTenPerChapterUntilBlanksAreIn`: headings and what-happens all seen, 10 details per chapter seen. The next new items are blanks. Once 5 blanks per chapter are seen too, the next are details.
  - `nothingFromAnUnstudiedChapter`. An item in chapters 2 and 9 is allowed when chapter 2 is studied.
  - `returnsFewerWhenThereIsLessToAsk`, down to an empty list.
  - `sameSeedSameReview`
  - `chapterPracticeTakesDueThenNewThenTheWeakestOfTheRest`, all from that chapter.
- [ ] **Step 4: Run (fails), implement `ChooseReview.kt`, run (passes).** The new-item order is: kind; then for details and blanks, everything within the chapter's remaining allowance (target minus how many of that kind and chapter are already in `memory`) before anything beyond it; then latest studied chapter first; then random. Beyond-allowance details and blanks come after all blanks within the allowance. The final list is shuffled so kinds are mixed.
- [ ] **Step 5: Write `StreakTest`.** Use 2027-01-03 (a Sunday, epoch day 20821) as day 0 of a week:
  - Practiced Sunday–Wednesday, today Wednesday → 4. Same days, today Thursday with nothing done yet → 4.
  - Missed Tuesday only, today Friday → 5.
  - Missed Tuesday and Wednesday, practiced Thursday and Friday, today Friday → 2.
  - Missed a Saturday and the next day, Sunday: both forgiven, in different weeks.
  - Nothing practiced → 0. Practiced once, three weeks ago → 0.
- [ ] **Step 6: Run (fails), implement, run (passes).** Walk back from today to the earliest practiced day. Today not yet practiced is not a miss. A second miss in a week stops the walk. Sunday-based week number: `(day + 4).floorDiv(7)`.
- [ ] **Step 7: Write `ChapterProgressTest`:** all strong → 100; only headings strong → 40; 5 of 10 details and nothing else → 10; a chapter with 7 details needs 7; 25 strong of 40 details counts as 10 of 10; a chapter with no headings shares that weight among the kinds it has; one item short of everything is never 100 (round down); level 2 does not count.
- [ ] **Step 8: Run (fails), implement, run (passes).** Then run `./gradlew :generation:jvmTest :shared-api:jvmTest`. Expected: PASS.
- [ ] **Step 9: Commit** "Practice: levels, choosing a review, streak and chapter progress".

### Task 3: The season setting

**Files:**
- Modify: `shared-api/src/commonMain/kotlin/net/markdrew/biblebowl/api/Dtos.kt`
- Modify: `web/src/jsMain/kotlin/net/markdrew/biblebowl/web/screens/AdminSeasonScreen.kt`
- Test: `shared-api/src/jvmTest/...` beside the existing season serialization tests; `server/.../SeasonRoutesTest.kt`

**Interfaces (produces):** `@Serializable enum class PracticeAccess { OFF, BY_LINK, ON }`; `SeasonDto.practiceAccess: PracticeAccess = PracticeAccess.OFF`.

- [ ] **Step 1: Write failing tests:** a stored season without the field reads as `OFF`; `PUT /seasons/current` with `BY_LINK` returns `BY_LINK` from `GET`.
- [ ] **Step 2: Run (fails), add the type and field, run (passes).** The season is stored as JSON, so no migration is needed.
- [ ] **Step 3: Add the control** under "Feature launch", as a `chipRow` labeled "Practice" with `Off`, `By link` and `On`, and the line "By link: any signed-in account can open it at #practice, but no menu shows it."
- [ ] **Step 4: Run** `./gradlew :shared-api:jvmTest :server:test :web:compileKotlinJs :app:compileKotlinDesktop`. Expected: PASS.
- [ ] **Step 5: Commit** "Season setting for practice: off, by link, on".

### Task 4: Storage, tied to people

**Files:**
- Create: `server/src/main/resources/db/migration/V8__practice.sql`
- Create in `server/.../data/`: `PracticeTables.kt`, `PracticeRepository.kt` (interface and in-memory), `PostgresPracticeRepository.kt`, `PracticePins.kt`
- Modify: `RegistrationRepositories.kt`, `PostgresRegistrationRepositories.kt`, `PostgresRepositories.kt` (`deleteAccount`), `Application.kt`
- Test: `server/.../PracticeRepositoryTest.kt` (in-memory), `PostgresRepositoryTest.kt` (same checks; add the new tables to `cleanTables`)

**Interfaces (produces):**

```kotlin
/** What the people store must know about practice. Called inside its transaction or lock. */
interface PersonHistory {
    fun hasHistory(personId: String): Boolean
    fun merge(keepId: String, mergeId: String)
    fun erase(personId: String)
    object None : PersonHistory
}

data class PracticeSession(val id: String, val personId: String, val studySet: String, val day: Int,
    val chapter: ChapterRef?,                       // null = the daily review
    val questions: List<PracticeQuestionDto>, val answers: Map<Int, List<Boolean>>, val completed: Boolean)
data class QuestionTotals(val questionKey: String, val division: Division?, val asked: Int, val right: Int,
    val totalMs: Long, val firstAsked: Int, val firstRight: Int, val firstTotalMs: Long)
data class VerseRun(val id: String, val day: Int, val total: Int, val right: Int, val elapsedMs: Long)
enum class AnswerOutcome { RECORDED, ALREADY_RECORDED, OUT_OF_ORDER }

interface PracticeRepository : PersonHistory {
    fun studiedThrough(personId: String, studySet: String): ChapterRef?
    fun setStudiedThrough(personId: String, studySet: String, through: ChapterRef)
    fun memory(personId: String, studySet: String): Map<String, MemoryState>
    fun dailySession(personId: String, studySet: String, day: Int): PracticeSession?
    fun session(personId: String, sessionId: String): PracticeSession?
    fun createSession(session: PracticeSession): PracticeSession   // an existing daily for that day wins
    fun recordAnswer(sessionId: String, index: Int, attempt: Int, correct: Boolean, elapsedMs: Long,
                     division: Division?, today: Int): AnswerOutcome
    fun completedDays(personId: String, studySet: String): Set<Int>
    fun addVerseRun(personId: String, studySet: String, run: VerseRun, division: Division?,
                    answers: List<VerseAnswerDto>): Boolean        // false = that run id was already saved
    fun verseRuns(personId: String, studySet: String): List<VerseRun>  // newest first
    fun questionTotals(studySet: String): List<QuestionTotals>
    fun eraseRetired(currentStudySet: String, today: Int): Int     // returns people erased
}

interface PracticePins {
    fun hasPin(userId: String): Boolean
    fun set(userId: String, pinHash: String)       // also clears failures
    /** Counts this try before checking it. Null = no PIN set, or five failures since the last success. */
    fun takeTry(userId: String): String?           // the stored hash
    fun clearFailures(userId: String)
}

// added to PeopleRepository
fun addPerson(name: String, birthdate: String, managedByUserId: String): PersonDto
fun removePerson(personId: String): Boolean        // false when they are on any registration
```

`PracticeQuestionDto` and `VerseAnswerDto` are defined here, in `shared-api/.../PracticeDtos.kt`:

```kotlin
@Serializable data class ChapterDto(val bookCode: String, val chapter: Int)
/** Empty choices = type the chapter. The browser checks the answer, so the right one is included. */
@Serializable data class PracticeQuestionDto(val itemKey: String, val kind: PracticeKind, val questionKey: String,
    val prompt: String, val choices: List<String> = emptyList(), val correctChoice: Int? = null,
    val acceptedChapters: List<ChapterDto> = emptyList(), val answer: String,
    val references: List<String> = emptyList(), val note: String? = null)
@Serializable data class VerseAnswerDto(val questionKey: String, val correct: Boolean, val elapsedMs: Long)
```

- [ ] **Step 1: Write the migration.** Five tables:
  - `practice_settings`: person_id, study_set, through_chapter (`ChapterRef.serialize()`), retired_day null. Key: person and set.
  - `practice_memory`: person_id, study_set, item_key, level (check 0–5), due_day. Key: all of the first three.
  - `practice_sessions`: id, person_id, study_set, day, chapter null, questions text, answers text, completed. Unique on (person, set, day) where chapter is null.
  - `find_verse_runs`: id, person_id, study_set, day, total, right_count, elapsed_ms.
  - `question_stats`: study_set, question_key, division (`''` when unknown), and six counters. Key: the first three.

  Each `person_id` references `people(id) ON DELETE CASCADE`. `users` gains `practice_pin_hash varchar(512)` and `practice_pin_failures int not null default 0`.
- [ ] **Step 2: Write the shared checks** as `abstract class PracticeRepositoryChecks`, run against both versions:
  - Through chapter, memory, sessions and runs read back as written.
  - A second `createSession` for the same daily returns the first one.
  - `recordAnswer` attempt 0 updates memory and marks first-try totals only if the item had no memory. Attempts 1 and 2 add to totals only.
  - The same index and attempt sent twice returns `ALREADY_RECORDED` and changes nothing. Attempt 2 before attempt 1 returns `OUT_OF_ORDER`.
  - The session completes when every question has a first answer. Only daily sessions appear in `completedDays`.
  - `merge`: the higher level wins, and on a tie the later due day; the later through chapter wins; two dailies on one day keep the completed one; runs all move.
  - `eraseRetired`: moving to a new set marks the old one and erases nothing. At 59 days nothing is erased. At 60 it is. Switching back before then clears the mark. Question totals always stay.
- [ ] **Step 3: Write the people checks,** also against both versions:
  - `rosterRemovalKeepsAPracticingChild`: a managed child with history is put on a roster by claim, then removed. The person and history remain. Without history they are deleted, as now.
  - `releaseAccountErasesPracticeForEveryone`: a registered child stays with no history; an unregistered one is gone.
  - `mergePeopleMovesPractice`, and a refused merge moves nothing.
  - `removePerson` refuses someone on a registration.
  - `deleteAccount` clears the PIN. `takeTry` returns null on the sixth try, and works again after `clearFailures`.
- [ ] **Step 4: Run** `./gradlew :server:test --tests '*Practice*' --tests '*PostgresRepositoryTest'` with `docker compose up -d postgres`. Expected: compile failure.
- [ ] **Step 5: Implement.** Both registration repositories take `history: PersonHistory = PersonHistory.None`. `mergePeople` calls `merge` just before deleting the merged person. `releaseAccount` calls `erase` for each person before pruning. `prunePersonIfOrphaned` keeps anyone with history. `recordAnswer` locks its session row for the transaction. `module` gains `practice`, `pins` and `clock: Clock = Clock.systemUTC()`, in-memory by default. In `main`, build the practice repository first and pass it to the registration repository.
- [ ] **Step 6: Run the same command, then all of** `./gradlew :server:test`. Expected: PASS. Check in the output that `PostgresRepositoryTest` did not print "skipping".
- [ ] **Step 7: Commit** "Practice storage, kept with the people registration already has".

### Task 5: Building questions

**Files:**
- Create in `server/.../study/practice/`: `PracticeCatalog.kt`, `FillBlank.kt`
- Create: `core/src/jvmMain/kotlin/net/markdrew/biblebowl/model/HeadingEvents.kt`
- Test: `server/.../PracticeCatalogTest.kt`, `core/src/jvmTest/.../HeadingEventsTest.kt`

**Interfaces:**
- Consumes: `ReviewItem`, `PracticeKind`, `PracticeQuestionDto`, `uniqueQuotations`, `versesByWording()`, `categoryResolution()`, `oneTimeWords()`.
- Produces:

```kotlin
data class HeadingEvent(val heading: VerseRef, val verse: String, val text: String)  // heading = its first verse
object HeadingEvents { fun load(studySet: StudySet): List<HeadingEvent> }            // empty when there is no file

class PracticeCatalogs(private val questions: QuestionRepository) {
    suspend fun forService(service: StudyDataService): PracticeCatalog  // text part kept per set, bank read each time
}
class PracticeCatalog {
    val items: List<ReviewItem>
    fun question(itemKey: String, level: Int, random: Random): PracticeQuestionDto?  // null = no longer askable
    fun findTheVerse(through: ChapterRef, random: Random, count: Int = 10): List<FindVerseQuestionDto>
}
@Serializable data class FindVerseQuestionDto(val questionKey: String, val quotation: String,
    val bookCode: String, val chapter: Int, val verse: Int)               // in PracticeDtos.kt
```

- [ ] **Step 1: Write `HeadingEventsTest`:** tab-separated `heading verse`, `event verse`, `text`; blank and `#` lines ignored; a line with the wrong number of columns fails naming the line; a set without `/<simpleName>/heading-events.tsv` gives an empty list. Run (fails), implement, run (passes).
- [ ] **Step 2: Write `PracticeCatalogTest`** with a fixture of five chapters, one repeated heading, one repeated verse, and names from the real word lists (`Joppa`, `Lydda`, `Tarsus`, `Antioch`, `Damascus`):
  - **Keys** are `H:`, `W:`, `F:` plus the first place's absolute verse, and `D:` plus the question id. A repeated heading or verse is one item listing each chapter.
  - **Heading, level 0 or 1:** four chapter choices in Bible order, chosen from the nearest chapters of the whole set, never another chapter that heading is in. **Level 2 or higher:** no choices, and `acceptedChapters` lists every right one.
  - **What happens:** uses the heading's events when it has any, otherwise a verse wholly inside that section. Four headings; none is another place that verse occurs.
  - **Detail:** choices shuffled, `correctChoice` pointing at the bank's answer. Questions with fewer than two choices, or whose answer isn't among them, are left out. So are unapproved ones and any without a chapter.
  - **Fill in the blank:** the word is replaced by `______` everywhere it occurs in the verse. Wrong choices come from the same word list (or, for a one-time word, from other one-time words), differ ignoring case, and are not elsewhere in the verse. The `DIVINE` list is never used. A verse with no usable word, or fewer than three wrong choices, is left out.
  - **Repeated wording** sets `note` to the sentence `PlaceQuestion.repeatNote` produces.
  - **One chapter studied:** every question still has four choices.
  - **Find the Verse:** only `uniqueQuotations` in studied chapters, and fewer than ten when there aren't ten.
- [ ] **Step 3: Run** `./gradlew :server:test --tests '*PracticeCatalogTest'` (fails), **implement, run (passes).** Stats keys (`questionKey`): the item key plus `:choose` or `:type` for headings, `:e<n>` or `:v<verse>` for what happens, `:<word>` for blanks; the item key alone for details; `V:<verse>:<hash of the words>` for Find the Verse.
- [ ] **Step 4: Commit** "Practice: build questions from the text and the question bank".

### Task 6: People, the PIN, and a child's device

**Files:**
- Modify: `JwtService.kt`, `Application.kt`, `PeopleRoutes.kt` (claim)
- Create in `server/.../`: `security/PracticeCaller.kt`, `routes/PracticePeopleRoutes.kt`
- Modify: `shared-api/.../PracticeDtos.kt`
- Test: `server/.../PracticePeopleRoutesTest.kt`

**Interfaces (produces):**

```kotlin
// JwtService: audience "tbb-practice", subject = person id, claim "uid" = account id, valid 365 days
fun issuePractice(userId: String, personId: String): String
val practiceVerifier: JWTVerifier
const val PRACTICE_AUTH = "practice"     // the named Ktor auth provider

class PracticeCaller(val user: UserRecord, val devicePersonId: String?)   // null = signed in as the account
/** Responds 401/403 itself and returns null when refused. Applies the season setting. */
suspend fun RoutingContext.practiceCaller(users: UserRepository, seasons: SeasonRepository): PracticeCaller?
/** The person in the path, if this caller may practice as them; otherwise responds 404. */
suspend fun RoutingContext.practicePerson(caller: PracticeCaller, people: PeopleRepository): PersonDto?

@Serializable data class PracticePersonDto(val id: String, val name: String, val firstName: String,
    val division: Division?, val isSelf: Boolean, val registered: Boolean)
@Serializable data class PracticePeopleResponse(val people: List<PracticePersonDto>, val hasPin: Boolean)
@Serializable data class AddPracticePersonRequest(val name: String, val birthdate: String)
@Serializable data class SetPinRequest(val pin: String)
/** Exactly one of pin and password. newPin is accepted only with the password. */
@Serializable data class SwitchRequest(val pin: String? = null, val password: String? = null,
    val personId: String? = null, val newPin: String? = null)
@Serializable data class PracticeDeviceResponse(val token: String, val person: PracticePersonDto)
```

| Endpoint | Token | Does |
|---|---|---|
| `GET /practice/people` | account | Lists the account's people, themselves first |
| `POST /practice/people` | account | Adds a child. The same name and birthday returns the existing one |
| `POST /practice/people/{id}/device` | account | Returns a child's token. 409 `pin_needed` until a PIN is set |
| `DELETE /practice/people/{id}/history` | account | Erases their practice |
| `DELETE /practice/people/{id}` | account | Removes them. 409 `registered_person` if on a registration, or if it is the caller |
| `PUT /practice/pin` | account | Sets a PIN of exactly 4 digits |
| `POST /practice/switch/people` | child's | With the PIN or password, lists the people |
| `POST /practice/switch` | child's | With the PIN or password and `personId`, returns that person's token |

- [ ] **Step 1: Write failing tests:**
  - Practice off: an ordinary account gets 403 `feature_disabled`; an administrator gets through. `BY_LINK` and `ON`: both get through.
  - An adult who has added nobody sees themselves. In the in-memory store, where accounts have no person, one is created and linked.
  - Adding validates a nonblank name of at most 120 characters and a real birthday from 1900 to today. A 6-year-old is accepted with a null division.
  - **A child's token** gets 401 from `/auth/me`, `/people/mine`, `/auth/delete-account`, and every account-only row above, and 404 for a brother or sister's id.
  - An account's token cannot reach another account's child.
  - Five wrong PINs, then the right PIN: 403 `pin_locked`. The password then works and unlocks it. `newPin` with a PIN is 400. A wrong password is 403 `wrong_secret`, never 401, so the app does not sign the device out.
  - After the account is deleted, or the child removed, the child's token gets 401.
  - **Claiming:** a parent adds a child, the coach enters the same name and birthday, and the parent redeems the code. One person remains, with the practice history and the registration. A different birthday leaves two.
  - An adult who claims their own registration by email match keeps the practice they did before claiming.
- [ ] **Step 2: Run** `./gradlew :server:test --tests '*PracticePeopleRoutesTest'` (fails). **Implement.** Routes that take either token use `authenticate(null, PRACTICE_AUTH)`. The PIN check calls `takeTry` first. Both switch endpoints share a new rate limit of 20 a minute per address. The claim route merges with `mergePeople(keepId = claimed, mergeId = added)` when the added person has no participations. A self-claim merges the account's previous own person the same way, before relinking.
- [ ] **Step 3: Run it again, then** `./gradlew :server:test`. Expected: PASS.
- [ ] **Step 4: Commit** "Practice: people, PIN and a child's own device token".

### Task 7: Reviews, answers and progress

**Files:**
- Create: `server/.../routes/PracticeRoutes.kt`
- Modify: `Application.kt` (register the routes), `PracticeDtos.kt`
- Test: `server/.../PracticeRoutesTest.kt`

**Interfaces (produces):**

```kotlin
@Serializable enum class DailyState { NOT_STARTED, IN_PROGRESS, DONE }
@Serializable data class PracticeHomeDto(val person: PracticePersonDto, val through: ChapterDto?,
    val streak: Int, val daily: DailyState, val answered: Int, val total: Int)
@Serializable data class PracticeSessionDto(val id: String, val questions: List<PracticeQuestionDto>,
    val answers: Map<Int, List<Boolean>>, val completed: Boolean)
@Serializable data class PracticeAnswerRequest(val index: Int, val attempt: Int, val correct: Boolean, val elapsedMs: Long)
@Serializable data class PracticeAnswerResponse(val completed: Boolean, val streak: Int)
@Serializable data class KindProgressDto(val kind: PracticeKind, val strong: Int, val needed: Int)
@Serializable data class ChapterProgressDto(val chapter: ChapterDto, val percent: Int, val kinds: List<KindProgressDto>)
@Serializable data class VerseRunDto(val date: String, val total: Int, val right: Int, val elapsedMs: Long)
@Serializable data class PracticeProgressDto(val chapters: List<ChapterProgressDto>, val verseRuns: List<VerseRunDto>)
```

All under `/practice/people/{id}`, with either token: `GET` (home), `PUT /through` (`ChapterDto`), `POST /daily`, `POST /chapter` (`ChapterDto`), `POST /sessions/{sessionId}/answers`, `GET /progress`.

- [ ] **Step 1: Write failing tests** with a fixed clock:
  - `/daily` before a chapter is set: 409 `through_needed`. A chapter outside the season: 400.
  - `/daily` twice in a day returns the same session, with its answers. After it is done, the same one, completed.
  - Answering all of them sets `completed` and a streak of 1. Attempts 1 and 2 are accepted; attempt 3 is 400.
  - **The same answer sent twice** gets 200 both times and one count in `questionTotals`.
  - **Across midnight Central:** started 11:50 pm, finished 12:10 am, it completes for the first day. A new `/daily` then starts the second day. Two days later, an answer gets 409 `session_expired`.
  - 11:30 pm Central on a day that is already tomorrow in UTC counts as today.
  - **Nothing to ask:** an empty review is returned completed and counts the day.
  - A chapter session does not change the streak.
  - Progress lists the study set's chapters in order, including unstudied ones at 0, and works for a set with several books.
  - A brother or sister's session id gets 404. An unapproved bank question is not in the next review, and its chapter's progress no longer counts it.
  - No response holds more than 20 verses. Missing ESV configuration gives the usual 503.
  - `elapsedMs` is limited to 0–120,000.
- [ ] **Step 2: Run** `./gradlew :server:test --tests '*PracticeRoutesTest'` (fails), **implement, run (passes).**
- [ ] **Step 3: Erase old history.** Test `sixtyDaysAfterTheBookChangesHistoryIsErased` through the routes with a moving clock. Call `eraseRetired` when the server starts and on the first practice request of each day. A failure is logged and never blocks the request.
- [ ] **Step 4: Run** `./gradlew :server:test`. Expected: PASS. **Commit** "Practice: daily review, chapter practice and progress".

### Task 8: Find the Verse on the server

**Files:** Modify `PracticeRoutes.kt`, `PracticeDtos.kt`. Test in `PracticeRoutesTest.kt`.

**Interfaces (produces):** `POST /practice/people/{id}/find-the-verse` → `List<FindVerseQuestionDto>`; `POST .../find-the-verse/runs` with `@Serializable data class FindVerseRunRequest(val runId: String, val answers: List<VerseAnswerDto>)` → `VerseRunDto`.

- [ ] **Step 1: Write failing tests:** ten unique quotations from studied chapters; a run is totaled by the server and shown in progress, newest first; the same `runId` sent twice saves once; 0 or more than 10 answers is 400; it changes neither memory nor the streak; its answers appear in `questionTotals` with `firstAsked` 0, because nothing records whether that person has seen a quotation before.
- [ ] **Step 2: Run (fails), implement, run (passes). Commit** "Practice: Find the Verse".

### Task 9: The client

**Files:** Modify `client/.../ApiClient.kt`. Test: `client/.../TbbApiRequestTest.kt`.

**Interfaces (produces),** on `TbbApi`: `var practiceToken: String?`, sent on practice calls in place of `token` whenever it is set, and never on any other call; `practicePeople()`, `addPracticePerson(req)`, `practiceDevice(personId)`, `erasePractice(personId)`, `removePracticePerson(personId)`, `setPracticePin(req)`, `practiceSwitchPeople(req)`, `practiceSwitch(req)`, `practiceHome(personId)`, `setStudiedThrough(personId, chapter)`, `startDaily(personId)`, `startChapterPractice(personId, chapter)`, `sendPracticeAnswer(personId, sessionId, req)`, `practiceProgress(personId)`, `findTheVerse(personId)`, `saveVerseRun(personId, req)`.

- [ ] **Step 1: Write failing tests** for each call's method, path and body, that a practice call carries `practiceToken` when set and `token` otherwise, and that `me()` never carries `practiceToken`.
- [ ] **Step 2: Run** `./gradlew :client:jvmTest` (fails), **implement, run (passes). Commit** "Client: practice calls".

### Task 10: Web, choosing who is practicing

**Files:**
- Create in `web/.../`: `PracticeDevice.kt`, `screens/PracticeScreen.kt`, `screens/PracticePeopleScreen.kt`
- Modify: `Session.kt`, `Routes.kt`, `Shell.kt`, `NavMenu.kt`, `screens/DownloadsScreen.kt` (`renderOverview`)

**Interfaces (produces):** `object PracticeDevice { val person: PracticePersonDto?; val isChildDevice: Boolean; fun handTo(res: PracticeDeviceResponse); fun practiceAs(person: PracticePersonDto); fun clear() }`. Local storage keys `tbb.practiceToken` and `tbb.practicePerson`. Routes `practice`, `practice/people`, `practice/review`, `practice/chapter/<ChapterRef.serialize()>`, `practice/progress`, `practice/find-the-verse`.

- [ ] **Step 1: Build `PracticeDevice`.** `handTo` stores the child's token and signs the account out of the browser. `Session.signedIn` and `Session.signOut` both call `clear`.
- [ ] **Step 2: Build the screens.** `practice/people` lists people with "Practice", "Erase practice" and "Remove", and a form to add a child. Choosing yourself keeps you signed in. Choosing a child asks for a new PIN the first time, then says: "This device now opens only Sam's practice. Your PIN switches to someone else." `practice` shows the Today page from the spec, asks for the chapter studied through when it is missing, and offers "Switch person". On a child's device that asks for the PIN, with "Use the password instead". Erase and Remove ask for confirmation and say what is lost.
- [ ] **Step 3: Add the gates.** With the setting off, only an administrator's account, or a device it handed to a child, gets past "Not open yet". The account menu and the study page show Practice only when it is `ON`, or to administrators with the "hidden until launch" badge. When the server answers 401 to a practice call, clear the device and show the sign-in page once.
- [ ] **Step 4: Run** `./gradlew :web:jsBrowserDistribution`. Expected: BUILD SUCCESSFUL. **Commit** "Web: choose who is practicing".

### Task 11: Web, the review and Progress

**Files:**
- Create in `web/.../`: `ui/QuestionCard.kt`, `screens/ReviewScreen.kt`, `screens/ProgressScreen.kt`
- Modify: `screens/QuizScreen.kt`
- Create: `generation/.../review/ReviewRun.kt`. Test: `ReviewRunTest.kt`

**Interfaces (produces):**

```kotlin
/** One sitting: what to show next. No network, no DOM. */
class ReviewRun(questions: List<PracticeQuestionDto>, answers: Map<Int, List<Boolean>>) {
    val current: Position?                       // null = finished
    val firstTryRight: Int; val answered: Int; val total: Int
    fun answer(correct: Boolean): Position       // the position just answered
    data class Position(val index: Int, val attempt: Int)
}
```

- [ ] **Step 1: Write `ReviewRunTest`:** asks each in order; a missed question returns after at least three others when that many are left, otherwise at the end; it returns at most twice, and not again once right; starting from saved answers continues at the first unanswered question, then the unfinished misses; an empty run is finished at once. Run (fails), implement, run (passes).
- [ ] **Step 2: Move the answering controls** (choice buttons, chapter entry, feedback, their keys) from `QuizScreen` into `ui/QuestionCard.kt`, used by both screens. The quiz must behave exactly as before: check all three quizzes in the browser with the keyboard and by touch, before and after.
- [ ] **Step 3: Build `ReviewScreen`.** Each answer shows feedback at once and goes into a queue that sends in order, retries after 2, 5 and 15 seconds, then every 30, and never blocks the next question. While anything is unsent, show "Saving…". The finish page waits for the queue, then shows how many were right the first time and the streak.
- [ ] **Step 4: Build `ProgressScreen`** as drawn in the spec: one box per chapter with its percent as text as well as the bar, grouped by book for a set with several, and the chapter's four lines with "Practice this". Below it, the Find the Verse runs.
- [ ] **Step 5: Run** `./gradlew :generation:jvmTest :web:jsBrowserDistribution`. Expected: PASS. **Commit** "Web: daily review and Progress".

### Task 12: Web, Find the Verse

**Files:** Create `web/.../screens/FindTheVerseScreen.kt`.

- [ ] **Step 1: Build it.** Start page: "Get your paper Bible." Then ten quotations, one at a time, with a book picker for sets with several books, and boxes for chapter and verse. The clock counts up beside "Test pace: 38 seconds each". A wrong answer shows the right reference. At the end, the score, the average time, and "Go again". `runId` is made when the run starts, so a retry saves once.
- [ ] **Step 2: Run** `./gradlew :web:jsBrowserDistribution`. Expected: BUILD SUCCESSFUL. **Commit** "Web: Find the Verse".

### Task 13: Privacy page, notes, and trying it for real

**Files:** Modify `site/content/privacy.md`, `.agents/AGENTS.md`.

- [ ] **Step 1: Update the privacy page** and its effective date, in its own style: names and birthdays of children added for practice, chapter studied through, and results; the PIN, kept as a one-way hash; that event registrars can look up those names and birthdays but not results; the two items kept on the device; question totals hold no names; erased 60 days after the season moves on; how to erase one child's practice; and that deleting an account erases practice for everyone on it, registered or not. In "Children", say an adult may add a child for practice.
- [ ] **Step 2: Update AGENTS.md:** the practice routes and setting, the child's token, that `PersonHistory` must be called by anything that deletes or merges people, and that practice questions and `heading-events.tsv` must not hold ESV text.
- [ ] **Step 3: Try it in a real browser,** with the local backend, an invented 28-chapter text in `ESV_CACHE_DIR`, and any value for `ESV_API_TOKEN`. At 390×844 by touch and 1280×800 by keyboard only: add a child, set a PIN, hand over, finish a review with some misses, reload halfway, go offline for three answers and come back, switch by PIN, lock the PIN and use the password, practice a chapter, finish Find the Verse, erase a child, and delete the account while the child's device is open.
- [ ] **Step 4: Run every suite CI runs** (`.github/workflows/ci.yml`). Expected: PASS. **Commit** "Privacy page and notes for practice".

### Task 14: What happens under each heading

**Files:** Create `core/src/jvmMain/resources/acts/heading-events.tsv`. Test: `server/.../HeadingEventsFileTest.kt`.

- [ ] **Step 1: Write the test:** every heading reference in the file is a well-formed verse in the set; each heading has 2 or 3 events; no event names its own chapter; no two events are the same.
- [ ] **Step 2: Draft two or three events for each of the 85 headings,** one sentence each in plain words, from the ESV text of that section. Check each against the text, with its verse reference, and never from memory. No sentence may copy six or more words in a row from the ESV. An event must fit only its own heading.
- [ ] **Step 3: Check the 85 headings against** `GET /study/headings`, and each reference against the section it is under.
- [ ] **Step 4: Open the pull request for Mark to review line by line.** It merges only after he approves the list.

## After the last merge

Mark's kids try it on staging. Then production is promoted with practice still off, and Mark sets it to **By link**.
