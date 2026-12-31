package net.markdrew.biblebowl.client

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.webSocketSession
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.delete
import io.ktor.client.request.forms.MultiPartFormDataContent
import io.ktor.client.request.forms.formData
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.put
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.Headers
import io.ktor.http.HttpHeaders
import io.ktor.http.contentType
import io.ktor.http.escapeIfNeeded
import io.ktor.http.isSuccess
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.cancel
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.AddCabinAssignmentRequest
import net.markdrew.biblebowl.api.AddPracticePersonRequest
import net.markdrew.biblebowl.api.AddTribeLeaderRequest
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.AssignMemberTeamRequest
import net.markdrew.biblebowl.api.AttachPersonRequest
import net.markdrew.biblebowl.api.AuthResponse
import net.markdrew.biblebowl.api.ChangePasswordRequest
import net.markdrew.biblebowl.api.ChapterDto
import net.markdrew.biblebowl.api.ClaimPersonRequest
import net.markdrew.biblebowl.api.ClaimPersonResponse
import net.markdrew.biblebowl.api.ClearPdfCacheResponse
import net.markdrew.biblebowl.api.CodeSuggestionResponse
import net.markdrew.biblebowl.api.CongregationDto
import net.markdrew.biblebowl.api.CreateCongregationRequest
import net.markdrew.biblebowl.api.DeleteAccountRequest
import net.markdrew.biblebowl.api.EnrollContestantRequest
import net.markdrew.biblebowl.api.FindVerseQuestionDto
import net.markdrew.biblebowl.api.FindVerseRunRequest
import net.markdrew.biblebowl.api.ForgotPasswordRequest
import net.markdrew.biblebowl.api.GameAnswerRequest
import net.markdrew.biblebowl.api.RaceAnswerRequest
import net.markdrew.biblebowl.api.GameDoorDto
import net.markdrew.biblebowl.api.GameSettingsDto
import net.markdrew.biblebowl.api.GradingSheetResponse
import net.markdrew.biblebowl.api.HeadingDto
import net.markdrew.biblebowl.api.HeadingSize
import net.markdrew.biblebowl.api.HostCommand
import net.markdrew.biblebowl.api.HostHomeDto
import net.markdrew.biblebowl.api.HostViewDto
import net.markdrew.biblebowl.api.HousingResponse
import net.markdrew.biblebowl.api.ImportScoresReport
import net.markdrew.biblebowl.api.ImportScoresRequest
import net.markdrew.biblebowl.api.IndexEntryDto
import net.markdrew.biblebowl.api.JoinRequest
import net.markdrew.biblebowl.api.LoginRequest
import net.markdrew.biblebowl.api.MergePeopleRequest
import net.markdrew.biblebowl.api.MergePeopleResponse
import net.markdrew.biblebowl.api.ModerateQuestionRequest
import net.markdrew.biblebowl.api.MyPeopleResponse
import net.markdrew.biblebowl.api.MyRegistrationResponse
import net.markdrew.biblebowl.api.MyScoresResponse
import net.markdrew.biblebowl.api.LIVE_SILENCE_MS
import net.markdrew.biblebowl.api.PLAYER_KEY_HEADER
import net.markdrew.biblebowl.api.PRACTICE_DEVICE_PERSON
import net.markdrew.biblebowl.api.PassageDto
import net.markdrew.biblebowl.api.PeopleSearchResponse
import net.markdrew.biblebowl.api.PersonRelation
import net.markdrew.biblebowl.api.PersonWithParticipationsDto
import net.markdrew.biblebowl.api.PlayerViewDto
import net.markdrew.biblebowl.api.PracticeAnswerRequest
import net.markdrew.biblebowl.api.PracticeAnswerResponse
import net.markdrew.biblebowl.api.PracticeDeviceResponse
import net.markdrew.biblebowl.api.PracticeHomeDto
import net.markdrew.biblebowl.api.PracticePeopleResponse
import net.markdrew.biblebowl.api.PracticePersonDto
import net.markdrew.biblebowl.api.PracticeProgressDto
import net.markdrew.biblebowl.api.PracticeSessionDto
import net.markdrew.biblebowl.api.QuestionDto
import net.markdrew.biblebowl.api.QuestionStatus
import net.markdrew.biblebowl.api.RegisterRequest
import net.markdrew.biblebowl.api.RegistrationDeskResponse
import net.markdrew.biblebowl.api.RegistrationDto
import net.markdrew.biblebowl.api.RegistrationUpdateResponse
import net.markdrew.biblebowl.api.ReorderStudyMaterialsRequest
import net.markdrew.biblebowl.api.ResetPasswordRequest
import net.markdrew.biblebowl.api.RoleGrant
import net.markdrew.biblebowl.api.SaveScoresRequest
import net.markdrew.biblebowl.api.ScoreEntryDto
import net.markdrew.biblebowl.api.SeasonDto
import net.markdrew.biblebowl.api.SetCheckoutDutyRequest
import net.markdrew.biblebowl.api.SetPaidRequest
import net.markdrew.biblebowl.api.SetPinRequest
import net.markdrew.biblebowl.api.SetRegistrationSiteRequest
import net.markdrew.biblebowl.api.SetScoresReleasedRequest
import net.markdrew.biblebowl.api.ShirtSize
import net.markdrew.biblebowl.api.StandingsResponse
import net.markdrew.biblebowl.api.StudyMaterialDto
import net.markdrew.biblebowl.api.StudyMaterialsResponse
import net.markdrew.biblebowl.api.StudyScopeParams
import net.markdrew.biblebowl.api.StudySection
import net.markdrew.biblebowl.api.SubmitQuestionRequest
import net.markdrew.biblebowl.api.SwitchRequest
import net.markdrew.biblebowl.api.TesterListResponse
import net.markdrew.biblebowl.api.TribesResponse
import net.markdrew.biblebowl.api.UpdateCongregationRequest
import net.markdrew.biblebowl.api.UpdateProfileRequest
import net.markdrew.biblebowl.api.UpsertCabinRequest
import net.markdrew.biblebowl.api.UpsertGuestRequest
import net.markdrew.biblebowl.api.UpsertIndividualRequest
import net.markdrew.biblebowl.api.UpsertRosterEntryRequest
import net.markdrew.biblebowl.api.UpsertStudyMaterialRequest
import net.markdrew.biblebowl.api.UpsertTeamRequest
import net.markdrew.biblebowl.api.UpsertTribeRequest
import net.markdrew.biblebowl.api.UserDto
import net.markdrew.biblebowl.api.VerseQuestionDto
import net.markdrew.biblebowl.api.VerseRunDto
import net.markdrew.biblebowl.model.Round

/**
 * Platform-provided HTTP client, pre-configured with JSON content negotiation.
 * CIO on JVM/desktop/Android, Js on Wasm; iOS adds its own actual later.
 */
expect fun createHttpClient(): HttpClient

/**
 * Per-request timeout for the shared client. Generous on purpose: the Fly backend scales to zero, so the
 * first request after idle waits out a JVM cold start (+ Postgres connect) that can take ~10-15s.
 */
internal const val BACKEND_REQUEST_TIMEOUT_MS: Long = 30_000L

/** How long to wait for a live connection, or a view asked for, before trying again. */
private const val LIVE_WAIT_MS = 12_000L

/**
 * The backend base URL for this platform. Web reads it from a `window.TBB_BACKEND_URL` global (injected
 * into the published page), so the same Wasm bundle runs against localhost in dev and the deployed
 * backend once served from GitHub Pages. Desktop/Android default to localhost for now.
 */
expect fun defaultBaseUrl(): String

/**
 * Thin typed client for the Ktor backend, shared across every platform. Holds the auth token and the
 * signed-in [user] in memory after sign-in so the UI can gate features on [UserDto.permissions].
 */
class TbbApi(val baseUrl: String = defaultBaseUrl()) {
    private val client: HttpClient = createHttpClient()

    var token: String? = null
        private set
    var user: UserDto? = null
        private set

    val isSignedIn: Boolean get() = token != null

    fun signOut() {
        token = null
        user = null
    }

    /**
     * The token of a child's device, which opens only that child's practice. While it's set, one person's practice
     * calls carry it in place of [token]; nothing else ever does.
     */
    var practiceToken: String? = null

    private fun HttpRequestBuilder.authorize(bearer: String? = token) {
        bearer?.let { header(HttpHeaders.Authorization, "Bearer $it") }
    }

    /** For calls about one person's practice, which take either token. */
    private fun HttpRequestBuilder.authorizePractice() = authorize(practiceToken ?: token)

    /**
     * Appends the canonical study-scope query parameters ([StudyScopeParams]): the study-set slug,
     * the Book enum code, and a book-relative chapter (under [chapterKey] — THROUGH_CHAPTER on
     * cumulative endpoints). All-null = the server's current-season default.
     */
    private fun HttpRequestBuilder.scopeParams(
        set: String?,
        book: String?,
        chapter: Int?,
        chapterKey: String = StudyScopeParams.CHAPTER,
        fromChapter: Int? = null,
    ) {
        if (set != null) parameter(StudyScopeParams.SET, set)
        if (book != null) parameter(StudyScopeParams.BOOK, book)
        if (chapter != null) parameter(chapterKey, chapter)
        if (fromChapter != null) parameter(StudyScopeParams.FROM_CHAPTER, fromChapter)
    }

    /** The verse decks take either chapter spelling; which one is the caller's "cumulative" choice. */
    private fun verseChapterKey(cumulative: Boolean): String =
        if (cumulative) StudyScopeParams.THROUGH_CHAPTER else StudyScopeParams.CHAPTER

    private fun remember(auth: AuthResponse): AuthResponse = auth.also {
        token = it.token
        user = it.user
    }

    suspend fun health(): String = client.get("$baseUrl/health").bodyOrThrow()

    /** Fetches the current season parameters (public; the site's params.js reads the same endpoint). */
    suspend fun currentSeason(): SeasonDto = client.get("$baseUrl/seasons/current").bodyOrThrow()

    /** Replaces the current season (requires SEASON_MANAGE; same year edits, new year rolls over). */
    suspend fun updateSeason(season: SeasonDto): SeasonDto =
        client.put("$baseUrl/seasons/current") {
            authorize(); contentType(ContentType.Application.Json); setBody(season)
        }.bodyOrThrow()

    suspend fun register(req: RegisterRequest): AuthResponse =
        remember(
            client.post("$baseUrl/auth/register") {
                contentType(ContentType.Application.Json); setBody(req)
            }.bodyOrThrow()
        )

    suspend fun login(req: LoginRequest): AuthResponse =
        remember(
            client.post("$baseUrl/auth/login") {
                contentType(ContentType.Application.Json); setBody(req)
            }.bodyOrThrow()
        )

    /** Asks the server to email a reset code; always succeeds for well-formed requests. */
    suspend fun forgotPassword(req: ForgotPasswordRequest) {
        client.post("$baseUrl/auth/forgot-password") {
            contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow<Unit>()
    }

    /** Redeems an emailed reset code for a new password; a success signs the user in. */
    suspend fun resetPassword(req: ResetPasswordRequest): AuthResponse =
        remember(
            client.post("$baseUrl/auth/reset-password") {
                contentType(ContentType.Application.Json); setBody(req)
            }.bodyOrThrow()
        )

    /** Changes the signed-in user's password (requires the current password; token stays valid). */
    suspend fun changePassword(req: ChangePasswordRequest) {
        client.post("$baseUrl/auth/change-password") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow<Unit>()
    }

    /**
     * Permanently deletes the signed-in user's account (requires the current password), then
     * forgets the session — the token is dead server-side from this point.
     */
    suspend fun deleteAccount(req: DeleteAccountRequest) {
        client.post("$baseUrl/auth/delete-account") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow<Unit>()
        signOut()
    }

    /** Fetches the signed-in user's profile (requires a token). */
    suspend fun me(): UserDto = client.get("$baseUrl/auth/me") { authorize() }.bodyOrThrow()

    /** Updates the signed-in user's profile (display name, birthdate/adult) and refreshes [user]. */
    suspend fun updateProfile(req: UpdateProfileRequest): UserDto =
        client.put("$baseUrl/auth/me") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow<UserDto>().also { user = it }

    /**
     * Re-fetches the signed-in user's profile and updates [user] — needed after a server-side role
     * change (e.g. creating a congregation grants a scoped COACH role) so [UserDto.permissions] and
     * the scoped grants are fresh without a sign-out/in.
     */
    suspend fun refreshUser(): UserDto = me().also { user = it }

    /**
     * Adopts a previously issued [token] (e.g. restored from the browser's localStorage) and rehydrates
     * [user] via `/auth/me`. Returns the user, or null — dropping the token — if the server rejects it
     * as no longer valid. Other failures (offline, cold start) keep the token and rethrow so the caller
     * can decide what a transient error means for it.
     */
    suspend fun restoreSession(token: String): UserDto? {
        this.token = token
        return try {
            me().also { user = it }
        } catch (e: ApiException) {
            if (e.status == 401 || e.status == 403) {
                signOut()
                null
            } else {
                throw e
            }
        }
    }

    /**
     * Lists questions; the server defaults to APPROVED when [status] is null. Scope is canonical
     * ([set] slug / [book] code / book-relative [chapter], see StudyScopeParams): no scope = the
     * current season's set; [set] = "all" is the whole archive; a bare [book] works in any season.
     */
    suspend fun questions(
        status: QuestionStatus? = null,
        chapter: Int? = null,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): List<QuestionDto> =
        client.get("$baseUrl/questions") {
            authorize()
            if (status != null) parameter("status", status.name)
            scopeParams(set, book, chapter, fromChapter = fromChapter)
        }.bodyOrThrow()

    suspend fun submitQuestion(req: SubmitQuestionRequest): QuestionDto =
        client.post("$baseUrl/questions") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    suspend fun vote(questionId: String): QuestionDto =
        client.post("$baseUrl/questions/$questionId/vote") { authorize() }.bodyOrThrow()

    suspend fun moderate(questionId: String, status: QuestionStatus): QuestionDto =
        client.post("$baseUrl/questions/$questionId/moderate") {
            authorize(); contentType(ContentType.Application.Json); setBody(ModerateQuestionRequest(status))
        }.bodyOrThrow()

    /**
     * Fetches a generated practice-test PDF for [round] (optionally chapter-filtered) as raw bytes.
     * [limit] caps bank-round (R2/R3) tests; [seed] reproduces the same text-round (R1/R4/R5) test.
     */
    suspend fun practiceTestPdf(
        round: Round,
        chapter: Int? = null,
        limit: Int? = null,
        seed: Int? = null,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): ByteArray =
        client.get("$baseUrl/generate/practice-test.pdf") {
            authorize()
            parameter("round", round.name)
            scopeParams(set, book, chapter, fromChapter = fromChapter)
            if (limit != null) parameter("limit", limit)
            if (seed != null) parameter("seed", seed)
        }.bodyOrThrow()

    /** Fetches a duplex flashcard deck PDF built from approved questions (filters optional). */
    suspend fun flashcardsPdf(
        chapter: Int? = null,
        round: Round? = null,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): ByteArray =
        client.get("$baseUrl/generate/flashcards.pdf") {
            authorize()
            scopeParams(set, book, chapter, fromChapter = fromChapter)
            if (round != null) parameter("round", round.name)
        }.bodyOrThrow()

    /** Lists the season book's ESV section headings (Round 5 material), optionally through a chapter. */
    suspend fun headings(
        throughChapter: Int? = null,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): List<HeadingDto> =
        client.get("$baseUrl/study/headings") {
            authorize()
            scopeParams(set, book, throughChapter, chapterKey = StudyScopeParams.THROUGH_CHAPTER, fromChapter = fromChapter)
        }.bodyOrThrow()

    /**
     * A random sample of [count] verse-quiz questions in scope (the server caps it at 50): each a
     * verse's wording with every place it occurs and the heading over each.
     */
    suspend fun verses(
        count: Int,
        throughChapter: Int? = null,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): List<VerseQuestionDto> =
        client.get("$baseUrl/study/verses") {
            authorize()
            scopeParams(set, book, throughChapter, chapterKey = StudyScopeParams.THROUGH_CHAPTER, fromChapter = fromChapter)
            parameter("count", count)
        }.bodyOrThrow()

    /** Fetches a chapter-headings flashcard deck PDF, optionally limited through a chapter. */
    suspend fun headingFlashcardsPdf(
        throughChapter: Int? = null,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): ByteArray =
        client.get("$baseUrl/generate/heading-flashcards.pdf") {
            authorize()
            scopeParams(set, book, throughChapter, chapterKey = StudyScopeParams.THROUGH_CHAPTER, fromChapter = fromChapter)
        }.bodyOrThrow()

    /** Fetches the one-page listing of every ESV section heading in the set, with its verse range. */
    suspend fun chapterHeadingsPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/chapter-headings.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }
            .bodyOrThrow()

    /**
     * Fetches a formatted PDF of the covered text (verse numbers, headings, poetry, footnotes) with
     * categorized name/number highlighting ([highlight], on by default server-side); set
     * [underlineUniqueWords] to also underline hapax words (those occurring exactly once in the
     * season book) and [chapterBreaksPage] to start each chapter on a new page. Chapter numbers render
     * inline with the first verse unless [useHeadingsForChapters] puts them on their own line
     * ([chapterEndLines] adds divider lines beside them); [verseOnNewLine] starts every prose verse
     * on a fresh line. [chapterHeading]/[sectionHeading] size each heading relative to the body text
     * and are independent — either may be the larger.
     */
    suspend fun bibleTextPdf(
        fontSize: Int? = null,
        twoColumns: Boolean = false,
        justified: Boolean = false,
        chapterBreaksPage: Boolean = false,
        useHeadingsForChapters: Boolean = false,
        chapterEndLines: Boolean = false,
        verseOnNewLine: Boolean = false,
        highlight: Boolean = true,
        underlineUniqueWords: Boolean = false,
        chapterHeading: HeadingSize = HeadingSize.DEFAULT_CHAPTER,
        sectionHeading: HeadingSize = HeadingSize.DEFAULT_SECTION,
        set: String? = null,
    ): ByteArray =
        client.get("$baseUrl/generate/bible-text.pdf") {
            authorize()
            scopeParams(set, book = null, chapter = null)
            if (fontSize != null) parameter("fontSize", fontSize)
            if (twoColumns) parameter("twoColumns", true)
            if (justified) parameter("justified", true)
            if (chapterBreaksPage) parameter("chapterBreaksPage", true)
            if (useHeadingsForChapters) parameter("useHeadingsForChapters", true)
            if (chapterEndLines) parameter("chapterEndLines", true)
            if (verseOnNewLine) parameter("verseOnNewLine", true)
            if (!highlight) parameter("highlight", false)
            if (underlineUniqueWords) parameter("underlineUniqueWords", true)
            if (chapterHeading != HeadingSize.DEFAULT_CHAPTER) parameter("chapterHeadingSize", chapterHeading.slug)
            if (sectionHeading != HeadingSize.DEFAULT_SECTION) parameter("sectionHeadingSize", sectionHeading.slug)
        }.bodyOrThrow()

    /** Lists the season's numbers index (every numeral/cardinal/ordinal/fraction and the verses it occurs in). */
    suspend fun numbersIndex(set: String? = null): List<IndexEntryDto> =
        client.get("$baseUrl/study/numbers") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the numbers-index PDF (alphabetical + by-frequency sections). */
    suspend fun numbersIndexPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/numbers-index.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Lists the season's names index (every proper name and the verses it occurs in). */
    suspend fun namesIndex(set: String? = null): List<IndexEntryDto> =
        client.get("$baseUrl/study/names") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the names-index PDF (alphabetical + by-frequency sections). */
    suspend fun namesIndexPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/names-index.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the men-index PDF (every man named in the season, alphabetical + by frequency). */
    suspend fun menIndexPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/men-index.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the women-index PDF (every woman named in the season, alphabetical + by frequency). */
    suspend fun womenIndexPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/women-index.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the places-index PDF (every place named in the season, alphabetical + by frequency). */
    suspend fun placesIndexPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/places-index.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the full word index (concordance) PDF — every significant word with its verses. */
    suspend fun fullIndexPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/full-index.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the one-time-words index PDF (alphabetical + in order of appearance). */
    suspend fun uniqueWordsIndexPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/unique-words-index.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the unique-words-by-chapter homework PDF (alphabetical per chapter, no references). */
    suspend fun uniqueWordsByChapterPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/unique-words-by-chapter.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the unique-word flashcard deck PDF (word on the front, its verse on the back). */
    suspend fun uniqueWordFlashcardsPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/unique-word-flashcards.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the unique-word flashcard deck as a Space-importable CSV (Front,Back + Markdown). */
    suspend fun uniqueWordFlashcardsCsv(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/unique-word-flashcards.csv") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the unique-word flashcard deck as a Quizlet paste-import file (Tab/Semicolon delimited). */
    suspend fun uniqueWordFlashcardsTxt(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/unique-word-flashcards.txt") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /**
     * Fetches the verse flashcard deck as a Space-importable CSV: one card per verse, its text up
     * front and its heading + reference behind it. Requires a signed-in user (401 otherwise) — the
     * deck carries the season's ESV text verse by verse.
     *
     * [cumulative] picks how [chapter] is spelled: `true` sends it as `throughChapter` (every verse
     * from the start of the set through it), `false` as a plain `chapter` (that chapter alone).
     */
    suspend fun spaceVersesCsv(
        chapter: Int? = null,
        cumulative: Boolean = false,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): ByteArray =
        client.get("$baseUrl/generate/space-verses.csv") {
            authorize()
            scopeParams(set, book, chapter, verseChapterKey(cumulative), fromChapter)
        }.bodyOrThrow()

    /** Fetches the same verse deck as a Quizlet paste-import file (Tab, blank line between cards). */
    suspend fun quizletVersesTxt(
        chapter: Int? = null,
        cumulative: Boolean = false,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): ByteArray =
        client.get("$baseUrl/generate/quizlet-verses.txt") {
            authorize()
            scopeParams(set, book, chapter, verseChapterKey(cumulative), fromChapter)
        }.bodyOrThrow()

    /** Fetches the multiple-choice study guide PDF (questions by chapter + answer key). */
    suspend fun studyGuidePdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/study-guide.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the study-guide answer copy PDF (correct choices starred inline, no key). */
    suspend fun studyGuideAnswersPdf(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/study-guide-answers.pdf") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /** Fetches the raw curated study-guide CSV (for coaches and question writers). */
    suspend fun studyGuideCsv(set: String? = null): ByteArray =
        client.get("$baseUrl/generate/study-guide.csv") { authorize(); scopeParams(set, book = null, chapter = null) }.bodyOrThrow()

    /**
     * Fetches a Space-importable CSV (Front,Back header, RFC 4180): the approved question bank
     * (prompt -> answer) or, with [headingsSource], the R5 headings (title -> chapter; [chapter]
     * scopes cumulatively).
     */
    suspend fun spaceQuestionsCsv(
        headingsSource: Boolean = false,
        round: Round? = null,
        chapter: Int? = null,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): ByteArray =
        client.get("$baseUrl/generate/space-questions.csv") {
            authorize()
            if (headingsSource) parameter("source", "headings")
            if (round != null) parameter("round", round.name)
            scopeParams(set, book, chapter, fromChapter = fromChapter)
        }.bodyOrThrow()

    /**
     * Fetches the same material as a Quizlet paste file in its importer's default shape (TAB between
     * term and definition, one card per line; params as [spaceQuestionsCsv]).
     */
    suspend fun quizletQuestionsTxt(
        headingsSource: Boolean = false,
        round: Round? = null,
        chapter: Int? = null,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): ByteArray =
        client.get("$baseUrl/generate/quizlet-questions.txt") {
            authorize()
            if (headingsSource) parameter("source", "headings")
            if (round != null) parameter("round", round.name)
            scopeParams(set, book, chapter, fromChapter = fromChapter)
        }.bodyOrThrow()

    /** Fetches a Kahoot-importable .xlsx (multiple-choice material only; params as [spaceQuestionsCsv]). */
    suspend fun kahootQuestionsXlsx(
        headingsSource: Boolean = false,
        round: Round? = null,
        chapter: Int? = null,
        set: String? = null,
        book: String? = null,
        fromChapter: Int? = null,
    ): ByteArray =
        client.get("$baseUrl/generate/kahoot-questions.xlsx") {
            authorize()
            if (headingsSource) parameter("source", "headings")
            if (round != null) parameter("round", round.name)
            scopeParams(set, book, chapter, fromChapter = fromChapter)
        }.bodyOrThrow()

    // --- Registration (coach flow; docs/gui-redesign.md §5E) ---

    /** Creates a congregation; the server grants the caller COACH scoped to it. 409 if it exists. */
    suspend fun createCongregation(req: CreateCongregationRequest): CongregationDto =
        client.post("$baseUrl/congregations") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** Case-insensitive congregation search (step-1 typeahead). */
    suspend fun searchCongregations(query: String): List<CongregationDto> =
        client.get("$baseUrl/congregations") { authorize(); parameter("query", query) }.bodyOrThrow()

    /** Suggests an available two-letter code derived from a congregation name (register form prefill). */
    suspend fun suggestCongregationCode(name: String): String =
        client.get("$baseUrl/congregations/code-suggestion") { authorize(); parameter("name", name) }
            .bodyOrThrow<CodeSuggestionResponse>().code

    /**
     * Edits a congregation's contact details (coach, window open); the two-letter state is fixed at
     * creation, so it isn't sent. 404 if unknown, 409 if the new name+city collides with another.
     */
    suspend fun updateCongregation(id: String, req: UpdateCongregationRequest): CongregationDto =
        client.put("$baseUrl/congregations/$id") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** The register screen's resume fetch: coached congregations, current registration, window state. */
    suspend fun myRegistration(): MyRegistrationResponse =
        client.get("$baseUrl/registration/mine") { authorize() }.bodyOrThrow()

    /** Pins the congregation's registration to a season event site (multi-site seasons; creates the draft). */
    suspend fun setRegistrationSite(congregationId: String, siteId: String): RegistrationUpdateResponse =
        client.put("$baseUrl/registration/$congregationId/site") {
            authorize(); contentType(ContentType.Application.Json); setBody(SetRegistrationSiteRequest(siteId))
        }.bodyOrThrow()

    /** Adds a team to the congregation's current-season registration (created on first team). */
    suspend fun addTeam(congregationId: String, name: String): RegistrationUpdateResponse =
        client.post("$baseUrl/registration/$congregationId/teams") {
            authorize(); contentType(ContentType.Application.Json); setBody(UpsertTeamRequest(name))
        }.bodyOrThrow()

    suspend fun renameTeam(teamId: String, name: String): RegistrationUpdateResponse =
        client.put("$baseUrl/registration/teams/$teamId") {
            authorize(); contentType(ContentType.Application.Json); setBody(UpsertTeamRequest(name))
        }.bodyOrThrow()

    suspend fun deleteTeam(teamId: String): RegistrationUpdateResponse =
        client.delete("$baseUrl/registration/teams/$teamId") { authorize() }.bodyOrThrow()

    /** Adds a roster entry (server enforces the 4-contestant cap and generates the claim code). */
    suspend fun addRosterEntry(teamId: String, req: UpsertRosterEntryRequest): RegistrationUpdateResponse =
        client.post("$baseUrl/registration/teams/$teamId/members") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    suspend fun updateRosterEntry(memberId: String, req: UpsertRosterEntryRequest): RegistrationUpdateResponse =
        client.put("$baseUrl/registration/members/$memberId") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    suspend fun deleteRosterEntry(memberId: String): RegistrationUpdateResponse =
        client.delete("$baseUrl/registration/members/$memberId") { authorize() }.bodyOrThrow()

    /**
     * Moves a youth contestant to [teamId] (same registration, ≤4), or frees it to the unassigned
     * pool when [teamId] is null. 409 when the target team is full. Also usable by a registrar.
     */
    suspend fun assignMemberTeam(memberId: String, teamId: String?): RegistrationUpdateResponse =
        client.put("$baseUrl/registration/members/$memberId/team") {
            authorize(); contentType(ContentType.Application.Json); setBody(AssignMemberTeamRequest(teamId))
        }.bodyOrThrow()

    /**
     * Enrolls a returning contestant into the current season — creates this year's roster entry from
     * the durable contestant, on [teamId] (or unassigned when null), with a freshly-collected
     * [shirtSize]. Like every registration mutation, the response carries the pared candidate list —
     * no [myRegistration] refetch needed.
     */
    /** [birthdate] is required for a workbook-seeded youth's first enrollment (records the real one). */
    suspend fun enrollContestant(
        congregationId: String,
        contestantId: String,
        shirtSize: ShirtSize,
        teamId: String? = null,
        birthdate: String? = null,
    ): RegistrationUpdateResponse =
        client.post("$baseUrl/registration/$congregationId/contestants/$contestantId/enroll") {
            authorize(); contentType(ContentType.Application.Json)
            setBody(EnrollContestantRequest(shirtSize, teamId, birthdate?.takeIf { it.isNotBlank() }))
        }.bodyOrThrow()

    /**
     * Registrar-only: attaches an existing [personId] (found via [searchPeople]) to [congregationId]'s
     * current-season registration as a contestant — the cross-congregation reuse path for a person
     * who moved congregations. 409 if they're already registered this season anywhere.
     */
    suspend fun attachPerson(
        congregationId: String,
        personId: String,
        shirtSize: ShirtSize,
        teamId: String? = null,
        birthdate: String? = null,
    ): RegistrationUpdateResponse =
        client.post("$baseUrl/admin/registration/$congregationId/attach-person") {
            authorize(); contentType(ContentType.Application.Json)
            setBody(AttachPersonRequest(personId, shirtSize, teamId, birthdate?.takeIf { it.isNotBlank() }))
        }.bodyOrThrow()

    /** Adds an individual (adult) contestant — adults compete individually, never on a team. */
    suspend fun addIndividual(congregationId: String, req: UpsertIndividualRequest): RegistrationUpdateResponse =
        client.post("$baseUrl/registration/$congregationId/individuals") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    suspend fun updateIndividual(individualId: String, req: UpsertIndividualRequest): RegistrationUpdateResponse =
        client.put("$baseUrl/registration/individuals/$individualId") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    suspend fun deleteIndividual(individualId: String): RegistrationUpdateResponse =
        client.delete("$baseUrl/registration/individuals/$individualId") { authorize() }.bodyOrThrow()

    /** Adds a registered guest — pays by age tier (9+ volunteer, 3–8 child, under-3 free) but is not a contestant. */
    suspend fun addGuest(congregationId: String, req: UpsertGuestRequest): RegistrationUpdateResponse =
        client.post("$baseUrl/registration/$congregationId/guests") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    suspend fun updateGuest(guestId: String, req: UpsertGuestRequest): RegistrationUpdateResponse =
        client.put("$baseUrl/registration/guests/$guestId") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    suspend fun deleteGuest(guestId: String): RegistrationUpdateResponse =
        client.delete("$baseUrl/registration/guests/$guestId") { authorize() }.bodyOrThrow()

    /** Submits (or re-submits) the congregation's registration for the current season. */
    suspend fun submitRegistration(congregationId: String): RegistrationUpdateResponse =
        client.post("$baseUrl/registration/$congregationId/submit") { authorize() }.bodyOrThrow()

    // --- Person-centric registration (schema redesign phase 4) ---

    /**
     * Claims a *person* by their coach-shared code (dashes/case ignored). The response says whether
     * the account now IS the person ([PersonRelation.SELF]) or manages them
     * ([PersonRelation.MANAGED]). 400/404/409 on bad codes.
     */
    suspend fun claimPerson(code: String): ClaimPersonResponse =
        client.post("$baseUrl/people/claim") {
            authorize(); contentType(ContentType.Application.Json); setBody(ClaimPersonRequest(code))
        }.bodyOrThrow()

    /** Every person the signed-in account is or manages, with their participations across seasons. */
    suspend fun myPeople(): MyPeopleResponse =
        client.get("$baseUrl/people/mine") { authorize() }.bodyOrThrow()

    /**
     * Registrar tool: people whose name matches [query] (blank lists all), with participations —
     * the lookup that feeds the merge tool (event-wide REGISTRATION_MANAGE).
     */
    suspend fun searchPeople(query: String): List<PersonWithParticipationsDto> =
        client.get("$baseUrl/admin/people") { authorize(); parameter("query", query) }
            .bodyOrThrow<PeopleSearchResponse>().people

    /**
     * Registrar tool: merges [mergeId] into [keepId] (event-wide REGISTRATION_MANAGE). 409 when the
     * two share a season (resolve the duplicate registration there first).
     */
    suspend fun mergePeople(keepId: String, mergeId: String): MergePeopleResponse =
        client.post("$baseUrl/admin/people/merge") {
            authorize(); contentType(ContentType.Application.Json); setBody(MergePeopleRequest(keepId, mergeId))
        }.bodyOrThrow()

    // --- Scoring (grading desk, release, my scores; docs/gui-redesign.md §5F) ---

    /**
     * The grading desk: every contestant this season with their entered scores (event-wide
     * SCORE_ENTER). [siteId] narrows the rows to one event site (a multi-site season); null = all.
     */
    suspend fun gradingSheet(siteId: String? = null): GradingSheetResponse =
        client.get("$baseUrl/admin/scores") {
            authorize(); if (siteId != null) parameter("siteId", siteId)
        }.bodyOrThrow()

    /** Batch-saves grading grid cells (null points clears one); returns the refreshed sheet. */
    suspend fun saveScores(scores: List<ScoreEntryDto>): GradingSheetResponse =
        client.put("$baseUrl/admin/scores") {
            authorize(); contentType(ContentType.Application.Json); setBody(SaveScoresRequest(scores))
        }.bodyOrThrow()

    /**
     * Applies a pasted/uploaded ZipGrade CSV export to the grading desk (event-wide SCORE_ENTER),
     * returning a reconciliation report. Idempotent — re-importing updates in place.
     */
    suspend fun importScores(csv: String): ImportScoresReport =
        client.post("$baseUrl/admin/scores/import") {
            authorize(); contentType(ContentType.Application.Json); setBody(ImportScoresRequest(csv))
        }.bodyOrThrow()

    /**
     * Releases or retracts one site's scores (event-wide SCORE_RELEASE). [siteId] null (or "")
     * targets the season-wide release — the only option in a site-less season.
     */
    suspend fun setScoresReleased(released: Boolean, siteId: String? = null): GradingSheetResponse =
        client.put("$baseUrl/admin/scores/release") {
            authorize(); contentType(ContentType.Application.Json); setBody(SetScoresReleasedRequest(released, siteId))
        }.bodyOrThrow()

    /** The signed-in user's visible released scores (owned entries + coached congregations). */
    suspend fun myScores(): MyScoresResponse =
        client.get("$baseUrl/scores/mine") { authorize() }.bodyOrThrow()

    /**
     * The division tally (event-wide SCORE_VIEW_ALL): every bracket ranked as grading progresses.
     * [siteId] narrows to one site's brackets (a multi-site season); null = all sites.
     */
    suspend fun standings(siteId: String? = null): StandingsResponse =
        client.get("$baseUrl/admin/scores/standings") {
            authorize(); if (siteId != null) parameter("siteId", siteId)
        }.bodyOrThrow()

    // --- Admin: registration desk & user management (docs/gui-redesign.md §5G) ---

    /**
     * The full registration desk — the current season by default, or a past [year] for review.
     * Requires event-wide REGISTRATION_MANAGE.
     */
    suspend fun registrationDesk(year: String? = null): RegistrationDeskResponse =
        client.get("$baseUrl/admin/registrations") {
            authorize()
            if (year != null) parameter("year", year)
        }.bodyOrThrow()

    /**
     * Every tester this season with per-site tester IDs and ZipGrade external IDs; fetching lazily
     * assigns numbers to the not-yet-numbered (append-only — assigned IDs never change). Requires
     * event-wide REGISTRATION_MANAGE or SCORE_ENTER.
     */
    suspend fun adminTesters(): TesterListResponse =
        client.get("$baseUrl/admin/testers") { authorize() }.bodyOrThrow()

    /**
     * Printable per-site nametags (item 14, F8); generating also assigns any missing tester IDs
     * (same append-only scheme as [adminTesters]). Registrar/admin only (attendee names include
     * minors'), hence the authenticated fetch rather than a public /generate link. Null [siteId] =
     * every site, one per-site page stack.
     */
    suspend fun nametagsPdf(siteId: String? = null): ByteArray =
        client.get("$baseUrl/admin/registrations/nametags.pdf") {
            authorize()
            if (siteId != null) parameter("siteId", siteId)
        }.bodyOrThrow()

    /**
     * The awards/ceremony booklet PDF (G5): top-[topN] per bracket in reverse announcement order,
     * one page stack per site, team member lists spelled out. Event-wide SCORE_VIEW_ALL. Null
     * [siteId] = every site.
     */
    suspend fun awardsPdf(siteId: String? = null, topN: Int = 10): ByteArray =
        client.get("$baseUrl/admin/scores/awards.pdf") {
            authorize()
            if (siteId != null) parameter("siteId", siteId)
            parameter("topN", topN)
        }.bodyOrThrow()

    /** Marks a registration's payment received, or clears it. Requires event-wide REGISTRATION_MANAGE. */
    suspend fun setRegistrationPaid(registrationId: String, paid: Boolean): RegistrationDto =
        client.put("$baseUrl/admin/registrations/$registrationId/paid") {
            authorize(); contentType(ContentType.Application.Json); setBody(SetPaidRequest(paid))
        }.bodyOrThrow()

    // --- Admin: housing / cabin assignments (item 15, F9) — all REGISTRATION_MANAGE ---

    /** The season's cabins with their assignment rows plus the check-out duty roster. */
    suspend fun housing(): HousingResponse =
        client.get("$baseUrl/admin/housing") { authorize() }.bodyOrThrow()

    /** Adds a cabin (name unique per season + site); returns the refreshed housing picture. */
    suspend fun addCabin(req: UpsertCabinRequest): HousingResponse =
        client.post("$baseUrl/admin/housing/cabins") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** Renames/re-sites/re-sizes a cabin; returns the refreshed housing picture. */
    suspend fun updateCabin(cabinId: String, req: UpsertCabinRequest): HousingResponse =
        client.put("$baseUrl/admin/housing/cabins/$cabinId") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** Deletes a cabin and its assignment rows; returns the refreshed housing picture. */
    suspend fun deleteCabin(cabinId: String): HousingResponse =
        client.delete("$baseUrl/admin/housing/cabins/$cabinId") { authorize() }.bodyOrThrow()

    /** Adds an assignment row (congregation × gender group and/or free-text label) to a cabin. */
    suspend fun addCabinAssignment(cabinId: String, req: AddCabinAssignmentRequest): HousingResponse =
        client.post("$baseUrl/admin/housing/cabins/$cabinId/assignments") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** Removes an assignment row; returns the refreshed housing picture. */
    suspend fun deleteCabinAssignment(assignmentId: String): HousingResponse =
        client.delete("$baseUrl/admin/housing/assignments/$assignmentId") { authorize() }.bodyOrThrow()

    /** Sets (non-blank) or clears (blank) a congregation's check-out duty adult. */
    suspend fun setCheckoutDuty(congregationId: String, adultName: String): HousingResponse =
        client.put("$baseUrl/admin/housing/checkout/$congregationId") {
            authorize(); contentType(ContentType.Application.Json); setBody(SetCheckoutDutyRequest(adultName))
        }.bodyOrThrow()

    // --- Admin: tribes & tribe leaders (item 16, F10) — all REGISTRATION_MANAGE ---

    /** The season's tribes with their assigned leaders. */
    suspend fun tribes(): TribesResponse =
        client.get("$baseUrl/admin/tribes") { authorize() }.bodyOrThrow()

    /** Adds a tribe (name unique per season + site); returns the refreshed tribe list. */
    suspend fun addTribe(req: UpsertTribeRequest): TribesResponse =
        client.post("$baseUrl/admin/tribes") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** Renames/re-sites a tribe; returns the refreshed tribe list. */
    suspend fun updateTribe(tribeId: String, req: UpsertTribeRequest): TribesResponse =
        client.put("$baseUrl/admin/tribes/$tribeId") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** Deletes a tribe and its leader rows; returns the refreshed tribe list. */
    suspend fun deleteTribe(tribeId: String): TribesResponse =
        client.delete("$baseUrl/admin/tribes/$tribeId") { authorize() }.bodyOrThrow()

    /** Assigns a leader (free-form adult name) to a tribe; returns the refreshed tribe list. */
    suspend fun addTribeLeader(tribeId: String, name: String): TribesResponse =
        client.post("$baseUrl/admin/tribes/$tribeId/leaders") {
            authorize(); contentType(ContentType.Application.Json); setBody(AddTribeLeaderRequest(name))
        }.bodyOrThrow()

    /** Removes an assigned leader; returns the refreshed tribe list. */
    suspend fun deleteTribeLeader(leaderId: String): TribesResponse =
        client.delete("$baseUrl/admin/tribes/leaders/$leaderId") { authorize() }.bodyOrThrow()

    /** Searches users by name/email fragment (USER_MANAGE). A blank query returns nothing. */
    suspend fun searchUsers(query: String): List<UserDto> =
        client.get("$baseUrl/users") { authorize(); parameter("query", query) }.bodyOrThrow()

    /** Permanently deletes another user's account on their behalf (USER_MANAGE; not admins, not yourself). */
    suspend fun deleteUser(userId: String) {
        client.delete("$baseUrl/users/$userId") { authorize() }.bodyOrThrow<Unit>()
    }

    /** Grants [grant] to [userId] (ROLE_GRANT); returns the updated user. Idempotent. */
    suspend fun grantRole(userId: String, grant: RoleGrant): UserDto =
        client.post("$baseUrl/users/$userId/roles") {
            authorize(); contentType(ContentType.Application.Json); setBody(grant)
        }.bodyOrThrow()

    /** Revokes [grant] from [userId] (grant identity as query params — DELETE bodies are unreliable). */
    suspend fun revokeRole(userId: String, grant: RoleGrant): UserDto =
        client.delete("$baseUrl/users/$userId/roles") {
            authorize()
            parameter("role", grant.role.name)
            parameter("scopeType", grant.scopeType.name)
            grant.scopeId?.let { parameter("scopeId", it) }
        }.bodyOrThrow()

    /**
     * Drops every server-cached generated PDF so the next download of each regenerates (for when the
     * generation code changes; requires SEASON_MANAGE). Returns how many were cleared.
     */
    suspend fun clearPdfCache(): ClearPdfCacheResponse =
        client.delete("$baseUrl/generate/cache") { authorize() }.bodyOrThrow()

    // --- Study materials (admin-curated section-page documents & links) ---

    /** The admin-curated extras of [set] (public), optionally narrowed to one [section]. */
    suspend fun studyMaterials(set: String? = null, section: StudySection? = null): List<StudyMaterialDto> =
        client.get("$baseUrl/study-materials") {
            if (set != null) parameter(StudyScopeParams.SET, set)
            if (section != null) parameter(StudyScopeParams.SECTION, section.slug)
        }.bodyOrThrow()

    /** A DOCUMENT material's exact original bytes (public; the web app links to the URL directly). */
    suspend fun studyMaterialFile(id: String): ByteArray =
        client.get("$baseUrl/study-materials/$id/file").bodyOrThrow()

    /** Adds an external link (SEASON_MANAGE); [req]`.type` must be LINK. */
    suspend fun createLinkMaterial(req: UpsertStudyMaterialRequest): StudyMaterialsResponse =
        client.post("$baseUrl/study-materials") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /**
     * Uploads a document to be served back byte-exact (SEASON_MANAGE); [req]`.type` must be
     * DOCUMENT. No JSON content type here — the multipart body carries its own boundary type.
     */
    suspend fun createDocumentMaterial(
        req: UpsertStudyMaterialRequest,
        fileName: String,
        fileContentType: String,
        bytes: ByteArray,
    ): StudyMaterialsResponse =
        client.post("$baseUrl/study-materials") {
            authorize()
            setBody(MultiPartFormDataContent(formData {
                append(
                    "metadata", Json.encodeToString(UpsertStudyMaterialRequest.serializer(), req),
                    Headers.build { append(HttpHeaders.ContentType, ContentType.Application.Json.toString()) },
                )
                append(
                    "file", bytes,
                    Headers.build {
                        append(HttpHeaders.ContentType, fileContentType)
                        append(HttpHeaders.ContentDisposition, "filename=${fileName.escapeIfNeeded()}")
                    },
                )
            }))
        }.bodyOrThrow()

    /** Metadata-only edit; the type is immutable (replace a file by delete + re-add). */
    suspend fun updateStudyMaterial(id: String, req: UpsertStudyMaterialRequest): StudyMaterialsResponse =
        client.put("$baseUrl/study-materials/$id") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** Rewrites a (set, section) group's display order to exactly [orderedIds]. */
    suspend fun reorderStudyMaterials(orderedIds: List<String>): StudyMaterialsResponse =
        client.put("$baseUrl/study-materials/order") {
            authorize(); contentType(ContentType.Application.Json)
            setBody(ReorderStudyMaterialsRequest(orderedIds))
        }.bodyOrThrow()

    suspend fun deleteStudyMaterial(id: String): StudyMaterialsResponse =
        client.delete("$baseUrl/study-materials/$id") { authorize() }.bodyOrThrow()

    // --- Practice: the account's people -------------------------------------------------------------

    /** Everyone the signed-in account may practice as, themselves first. */
    suspend fun practicePeople(): PracticePeopleResponse =
        client.get("$baseUrl/practice/people") { authorize() }.bodyOrThrow()

    /** Adds a child, or returns the one already there with the same name and birthday. */
    suspend fun addPracticePerson(req: AddPracticePersonRequest): PracticePersonDto =
        client.post("$baseUrl/practice/people") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    suspend fun setPracticePin(req: SetPinRequest) {
        client.put("$baseUrl/practice/pin") {
            authorize(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow<Unit>()
    }

    /** A token for a device that only [personId] will use; keep it in [practiceToken] there. Needs a PIN set. */
    suspend fun practiceDevice(personId: String): PracticeDeviceResponse =
        client.post("$baseUrl/practice/people/$personId/device") { authorize() }.bodyOrThrow()

    /** Signs out every child's device this account has set up. */
    suspend fun signOutPracticeDevices() {
        client.delete("$baseUrl/practice/devices") { authorize() }.bodyOrThrow<Unit>()
    }

    /** Erases everything [personId] has practiced, but keeps the person. */
    suspend fun erasePractice(personId: String) {
        client.delete("$baseUrl/practice/people/$personId/history") { authorize() }.bodyOrThrow<Unit>()
    }

    suspend fun removePracticePerson(personId: String) {
        client.delete("$baseUrl/practice/people/$personId") { authorize() }.bodyOrThrow<Unit>()
    }

    /** From a child's device, with the PIN or the account password: who it could change to. */
    suspend fun practiceSwitchPeople(req: SwitchRequest): PracticePeopleResponse =
        client.post("$baseUrl/practice/switch/people") {
            authorize(practiceToken); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** From a child's device, with the PIN or the account password: a token for someone else on the account. */
    suspend fun practiceSwitch(req: SwitchRequest): PracticeDeviceResponse =
        client.post("$baseUrl/practice/switch") {
            authorize(practiceToken); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    // --- Practice: one person -----------------------------------------------------------------------

    /** A child's device is always "me", because their id can change when a registration is joined to them. */
    private fun practiceUrl(personId: String): String =
        "$baseUrl/practice/people/${if (practiceToken == null) personId else PRACTICE_DEVICE_PERSON}"

    suspend fun practiceHome(personId: String): PracticeHomeDto =
        client.get("${practiceUrl(personId)}") { authorizePractice() }.bodyOrThrow()

    /** Sets the last chapter [personId] has studied. */
    suspend fun setStudiedThrough(personId: String, chapter: ChapterDto): PracticeHomeDto =
        client.put("${practiceUrl(personId)}/through") {
            authorizePractice(); contentType(ContentType.Application.Json); setBody(chapter)
        }.bodyOrThrow()

    /** Today's review: a new one, or the one already started. */
    suspend fun startDaily(personId: String): PracticeSessionDto =
        client.post("${practiceUrl(personId)}/daily") { authorizePractice() }.bodyOrThrow()

    suspend fun startChapterPractice(personId: String, chapter: ChapterDto): PracticeSessionDto =
        client.post("${practiceUrl(personId)}/chapter") {
            authorizePractice(); contentType(ContentType.Application.Json); setBody(chapter)
        }.bodyOrThrow()

    /** Safe to send again after a lost connection: the server counts each try once. */
    suspend fun sendPracticeAnswer(personId: String, sessionId: String, req: PracticeAnswerRequest): PracticeAnswerResponse =
        client.post("${practiceUrl(personId)}/sessions/$sessionId/answers") {
            authorizePractice(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    suspend fun practiceProgress(personId: String): PracticeProgressDto =
        client.get("${practiceUrl(personId)}/progress") { authorizePractice() }.bodyOrThrow()

    /** Up to ten quotations to look up. */
    suspend fun findTheVerse(personId: String): List<FindVerseQuestionDto> =
        client.post("${practiceUrl(personId)}/find-the-verse") { authorizePractice() }.bodyOrThrow()

    /** Safe to send again: a run is saved once under its id. */
    suspend fun saveVerseRun(personId: String, req: FindVerseRunRequest): VerseRunDto =
        client.post("${practiceUrl(personId)}/find-the-verse/runs") {
            authorizePractice(); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    // --- Live games ---------------------------------------------------------------------------------

    suspend fun hostHome(): HostHomeDto = client.get("$baseUrl/games/mine") { authorize() }.bodyOrThrow()

    /** Opens a game with questions chosen for [settings]. */
    suspend fun createGame(settings: GameSettingsDto): HostViewDto =
        client.post("$baseUrl/games") {
            authorize(); contentType(ContentType.Application.Json); setBody(settings)
        }.bodyOrThrow()

    /** Before the game starts: other [settings], with questions chosen again. */
    suspend fun changeGame(code: String, settings: GameSettingsDto): HostViewDto =
        client.put("${gameUrl(code)}/settings") {
            authorize(); contentType(ContentType.Application.Json); setBody(settings)
        }.bodyOrThrow()

    suspend fun commandGame(code: String, command: HostCommand) {
        client.post("${gameUrl(code)}/host") {
            authorize(); contentType(ContentType.Application.Json); setBody<HostCommand>(command)
        }.bodyOrThrow<Unit>()
    }

    /** The verses around the answer on screen. */
    suspend fun gamePassage(code: String): PassageDto = client.get("${gameUrl(code)}/passage") { authorize() }.bodyOrThrow()

    /** Ends the game and erases it. */
    suspend fun closeGame(code: String) {
        client.delete(gameUrl(code)) { authorize() }.bodyOrThrow<Unit>()
    }

    /** Whether [code] is an open game. */
    suspend fun gameDoor(code: String): GameDoorDto = client.get(gameUrl(code)).bodyOrThrow()

    /** Safe to send again. A guest sends no token, so an old one can't keep them out. */
    suspend fun joinGame(code: String, req: JoinRequest): PlayerViewDto =
        client.post("${gameUrl(code)}/players") {
            if (req.members.any { it.personId != null }) authorizePractice()
            contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** Safe to send again: the first answer stands. */
    suspend fun answerGame(code: String, key: String, req: GameAnswerRequest) {
        client.post("${gameUrl(code)}/answers") {
            header(PLAYER_KEY_HEADER, key); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow<Unit>()
    }

    /** Answers a question in a race, and gets what to show next. Safe to send again: the first answer stands. */
    suspend fun answerRace(code: String, key: String, req: RaceAnswerRequest): PlayerViewDto =
        client.post("${gameUrl(code)}/race/answers") {
            header(PLAYER_KEY_HEADER, key); contentType(ContentType.Application.Json); setBody(req)
        }.bodyOrThrow()

    /** What the big screen shows at the moment. */
    suspend fun hostLook(code: String): HostViewDto =
        client.get("${gameUrl(code)}/host") { authorize(); askQuickly() }.bodyOrThrow()

    /** What the big screen shows, as it changes. */
    fun hostView(code: String): LiveView<HostViewDto> = LiveView(
        connect = { onView -> connect("${gameUrl(code)}/host/live", token.orEmpty(), onView) },
        poll = { hostLook(code) },
    )

    /** What the device that joined with [key] shows. */
    fun playerView(code: String, key: String): LiveView<PlayerViewDto> = LiveView(
        connect = { onView -> connect("${gameUrl(code)}/player/live", key, onView) },
        poll = { client.get("${gameUrl(code)}/player") { header(PLAYER_KEY_HEADER, key); askQuickly() }.bodyOrThrow() },
    )

    private fun gameUrl(code: String): String = "$baseUrl/games/$code"

    /** Something newer is worth more than an answer that takes this long. */
    private fun HttpRequestBuilder.askQuickly() = timeout { requestTimeoutMillis = LIVE_WAIT_MS }

    /** Shows views from the live connection at [url] until it ends, or goes quiet for longer than a working one ever is. */
    private suspend inline fun <reified V> connect(url: String, first: String, onView: (V) -> Unit) {
        val session = withTimeoutOrNull(LIVE_WAIT_MS) { client.webSocketSession(url.replaceFirst("http", "ws")) } ?: return
        try {
            session.send(Frame.Text(first))
            while (true) {
                val next = withTimeoutOrNull(LIVE_SILENCE_MS) { session.incoming.receiveCatching().getOrNull() } ?: return
                val text = (next as? Frame.Text)?.readText().orEmpty()
                if (text.isNotEmpty()) onView(liveJson.decodeFromString(text))
            }
        } finally {
            session.cancel()
        }
    }

    /**
     * Returns the response body decoded as [T], or throws [ApiException] with the server's error message on
     * a non-2xx status. Without this the client would try to deserialize an [ApiError] body as [T] and
     * surface a cryptic JsonConvertException dump — or, for byte endpoints, happily "download" the JSON
     * error body as a `.pdf` that the browser then reports as corrupt with no clue what actually went wrong.
     */
    private suspend inline fun <reified T> HttpResponse.bodyOrThrow(): T {
        if (status.isSuccess()) return body()
        val raw = runCatching { bodyAsText() }.getOrNull()
        val error = raw?.let { runCatching { errorJson.decodeFromString<ApiError>(it) }.getOrNull() }
        val message = error?.message
            ?: raw?.takeIf { it.isNotBlank() }
            ?: "Server returned $status"
        throw ApiException(message, status.value, error?.code)
    }

    companion object {
        private val errorJson = Json { ignoreUnknownKeys = true }
        private val liveJson = Json { ignoreUnknownKeys = true }

        // Local dev default; the web build points at the deployed Cloud Run URL at build time.
        const val DEFAULT_BASE_URL = "http://localhost:8080"
    }
}

/**
 * Thrown when a backend request fails; [message] carries the server's human-readable reason,
 * [status] the HTTP status code (null when the failure happened before a response arrived), and
 * [errorCode] the machine-readable [ApiError.code] when the body carried one (lets callers branch
 * on the specific error, e.g. "code_taken" vs "congregation_exists").
 */
class ApiException(message: String, val status: Int? = null, val errorCode: String? = null) : Exception(message)
