package net.markdrew.biblebowl.server

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.kotlinx.json.json
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationCall
import io.ktor.server.application.install
import io.ktor.server.auth.Authentication
import io.ktor.server.auth.jwt.JWTPrincipal
import io.ktor.server.auth.jwt.jwt
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.ktor.server.plugins.calllogging.CallLogging
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.plugins.cors.routing.CORS
import io.ktor.server.plugins.origin
import io.ktor.server.plugins.ratelimit.RateLimit
import io.ktor.server.plugins.statuspages.StatusPages
import io.ktor.server.response.respond
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import io.ktor.server.websocket.WebSockets
import io.ktor.server.websocket.pingPeriod
import io.ktor.server.websocket.timeout
import kotlinx.coroutines.launch
import java.nio.file.Path
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.serialization.json.Json
import net.markdrew.biblebowl.api.ApiError
import net.markdrew.biblebowl.api.PLAYER_KEY_HEADER
import net.markdrew.biblebowl.api.Role
import net.markdrew.biblebowl.api.RoleGrant
import net.markdrew.biblebowl.server.data.CongregationRepository
import net.markdrew.biblebowl.server.data.DatabaseFactory
import net.markdrew.biblebowl.server.data.GameRepository
import net.markdrew.biblebowl.server.game.GameRecords
import net.markdrew.biblebowl.server.game.LiveGames
import net.markdrew.biblebowl.server.routes.gameRoutes
import net.markdrew.biblebowl.server.data.InMemoryCongregationRepository
import net.markdrew.biblebowl.server.data.InMemoryGameRepository
import net.markdrew.biblebowl.server.data.PostgresGameRepository
import net.markdrew.biblebowl.server.data.InMemoryPracticeRepository
import net.markdrew.biblebowl.server.data.InMemoryQuestionRepository
import net.markdrew.biblebowl.server.data.InMemoryRegistrationRepository
import net.markdrew.biblebowl.server.data.HousingRepository
import net.markdrew.biblebowl.server.data.TribeRepository
import net.markdrew.biblebowl.server.data.InMemoryHousingRepository
import net.markdrew.biblebowl.server.data.InMemoryTribeRepository
import net.markdrew.biblebowl.server.data.InMemoryScoreRepository
import net.markdrew.biblebowl.server.data.InMemoryStudyMaterialRepository
import net.markdrew.biblebowl.server.data.PostgresStudyMaterialRepository
import net.markdrew.biblebowl.server.data.StudyMaterialRepository
import net.markdrew.biblebowl.server.data.InMemorySeasonRepository
import net.markdrew.biblebowl.server.data.InMemoryPasswordResetRepository
import net.markdrew.biblebowl.server.data.InMemoryTesterIdRepository
import net.markdrew.biblebowl.server.data.InMemoryUserRepository
import net.markdrew.biblebowl.server.data.PostgresCongregationRepository
import net.markdrew.biblebowl.server.data.PostgresHousingRepository
import net.markdrew.biblebowl.server.data.PostgresTribeRepository
import net.markdrew.biblebowl.server.data.PostgresQuestionRepository
import net.markdrew.biblebowl.server.data.PostgresRegistrationRepository
import net.markdrew.biblebowl.server.data.PostgresScoreRepository
import net.markdrew.biblebowl.server.data.PostgresSeasonRepository
import net.markdrew.biblebowl.server.data.PasswordResetRepository
import net.markdrew.biblebowl.server.data.PostgresPasswordResetRepository
import net.markdrew.biblebowl.server.data.PostgresTesterIdRepository
import net.markdrew.biblebowl.server.data.PostgresPracticeRepository
import net.markdrew.biblebowl.server.data.PostgresUserRepository
import net.markdrew.biblebowl.server.data.QuestionRepository
import net.markdrew.biblebowl.server.data.RegistrationRepository
import net.markdrew.biblebowl.server.data.ScoreRepository
import net.markdrew.biblebowl.server.data.SeasonRepository
import net.markdrew.biblebowl.server.data.TesterIdRepository
import net.markdrew.biblebowl.server.data.UserRepository
import net.markdrew.biblebowl.server.esv.EsvPassageService
import net.markdrew.biblebowl.server.esv.FileEsvCache
import net.markdrew.biblebowl.server.esv.PostgresEsvCache
import net.markdrew.biblebowl.server.email.EmailService
import net.markdrew.biblebowl.server.email.LogOnlyEmailService
import net.markdrew.biblebowl.server.email.emailServiceFromEnv
import net.markdrew.biblebowl.server.routes.AUTH_RATE_LIMIT
import net.markdrew.biblebowl.server.routes.GENERATE_RATE_LIMIT
import net.markdrew.biblebowl.server.routes.adminRegistrationRoutes
import net.markdrew.biblebowl.server.routes.authRoutes
import net.markdrew.biblebowl.server.routes.generateRoutes
import net.markdrew.biblebowl.server.routes.housingRoutes
import net.markdrew.biblebowl.server.routes.tribeRoutes
import net.markdrew.biblebowl.server.data.PeopleRepository
import net.markdrew.biblebowl.server.routes.peopleRoutes
import net.markdrew.biblebowl.server.routes.questionRoutes
import net.markdrew.biblebowl.server.routes.registrationRoutes
import net.markdrew.biblebowl.server.routes.seedRoutes
import net.markdrew.biblebowl.server.routes.scoreRoutes
import net.markdrew.biblebowl.server.routes.seasonRoutes
import net.markdrew.biblebowl.server.routes.studyMaterialRoutes
import net.markdrew.biblebowl.server.routes.studyRoutes
import net.markdrew.biblebowl.server.routes.testerRoutes
import net.markdrew.biblebowl.server.routes.userRoutes
import net.markdrew.biblebowl.server.security.JwtService
import net.markdrew.biblebowl.server.security.Passwords
import net.markdrew.biblebowl.server.study.InMemoryPdfCache
import net.markdrew.biblebowl.server.study.PdfCache
import net.markdrew.biblebowl.server.study.PostgresAnnotationCache
import net.markdrew.biblebowl.server.study.PostgresPdfCache
import net.markdrew.biblebowl.server.routes.currentStudySet
import net.markdrew.biblebowl.server.study.StudyDataRegistry
import net.markdrew.biblebowl.server.data.InMemoryPracticePins
import net.markdrew.biblebowl.server.data.PostgresPracticePins
import net.markdrew.biblebowl.server.data.PracticePins
import net.markdrew.biblebowl.server.data.PracticeRepository
import net.markdrew.biblebowl.server.routes.PRACTICE_SWITCH_RATE_LIMIT
import net.markdrew.biblebowl.server.routes.practicePeopleRoutes
import net.markdrew.biblebowl.server.routes.practiceRoutes
import net.markdrew.biblebowl.server.data.RetiredPractice
import net.markdrew.biblebowl.server.study.practice.PracticeCatalogs
import net.markdrew.biblebowl.server.security.PRACTICE_AUTH
import java.time.Clock

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    // Use Postgres when configured (production / docker-compose dev); fall back to in-memory otherwise.
    val db = if (System.getenv("DATABASE_URL") != null) DatabaseFactory.connect() else null
    val users = db?.let(::PostgresUserRepository) ?: InMemoryUserRepository()
    val questions = db?.let(::PostgresQuestionRepository) ?: InMemoryQuestionRepository()
    val seasons = db?.let(::PostgresSeasonRepository) ?: InMemorySeasonRepository()
    val congregations = db?.let(::PostgresCongregationRepository) ?: InMemoryCongregationRepository()
    val practice = db?.let(::PostgresPracticeRepository) ?: InMemoryPracticeRepository()
    val pins = db?.let(::PostgresPracticePins) ?: InMemoryPracticePins()
    val games = db?.let { PostgresGameRepository(it) } ?: InMemoryGameRepository()
    val registrations = db?.let { PostgresRegistrationRepository(it, history = practice) }
        ?: InMemoryRegistrationRepository(congregations, history = practice)
    val scores = db?.let(::PostgresScoreRepository) ?: InMemoryScoreRepository()
    val housing = db?.let(::PostgresHousingRepository) ?: InMemoryHousingRepository()
    val tribes = db?.let(::PostgresTribeRepository) ?: InMemoryTribeRepository()
    val testerIds = db?.let(::PostgresTesterIdRepository) ?: InMemoryTesterIdRepository()
    val resets = db?.let(::PostgresPasswordResetRepository) ?: InMemoryPasswordResetRepository()
    val studyMaterials = db?.let(::PostgresStudyMaterialRepository) ?: InMemoryStudyMaterialRepository()
    // Prod uses the Postgres cache; local dev (no DATABASE_URL) uses a persisted on-disk cache so repeated
    // runs never re-hit the ESV API — only a first run (cache miss) or ESV_CACHE_REFRESH re-fetches. It
    // lives under the user's home (~/.cache/texas-bible-bowl/esv) so it survives git cleans and fresh clones.
    val esvCacheDir = System.getenv("ESV_CACHE_DIR")
        ?.let { Path.of(it) }
        ?: Path.of(System.getProperty("user.home"), ".cache", "texas-bible-bowl", "esv")
    val esvCache = db?.let(::PostgresEsvCache) ?: FileEsvCache(
        dir = esvCacheDir,
        refresh = System.getenv("ESV_CACHE_REFRESH")?.toBooleanStrictOrNull() == true,
    )
    val esv = EsvPassageService(client = HttpClient(CIO), cache = esvCache)
    // Persist the text-analysis (highlight category) resolution in Postgres when available, so it survives
    // scale-to-zero restarts instead of being recomputed on each cold start.
    val study = StudyDataRegistry(esv, annotationCache = db?.let(::PostgresAnnotationCache))
    // Compiled-PDF cache: Postgres in prod (survives scale-to-zero), bounded in-memory in local dev.
    val pdfCache = db?.let(::PostgresPdfCache) ?: InMemoryPdfCache()
    // Best-effort: an empty question bank is a degraded state, not a reason to block boot/health checks.
    runCatching { seedStudyGuideQuestions(users, questions, seasons) }.onFailure {
        org.slf4j.LoggerFactory.getLogger("net.markdrew.biblebowl.server.Application")
            .warn("Study-guide seeding failed", it)
    }
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        module(
            users, questions, esv = esv, study = study, seasons = seasons, pdfCache = pdfCache,
            congregations = congregations, practice = practice, pins = pins, games = games, registrations = registrations,
            scores = scores,
            housing = housing,
            tribes = tribes,
            testerIds = testerIds,
            resets = resets,
            studyMaterials = studyMaterials,
            email = emailServiceFromEnv(),
        )
    }.start(wait = true)
}

/**
 * The application module. Repositories and [jwt] are injectable so tests can supply in-memory doubles or
 * pre-seeded data. In production these default to the in-memory implementations until Phase 1 wires Postgres.
 */
fun Application.module(
    users: UserRepository = InMemoryUserRepository(),
    questions: QuestionRepository = InMemoryQuestionRepository(),
    jwt: JwtService = JwtService(),
    esv: EsvPassageService? = null,
    study: StudyDataRegistry? = esv?.let { StudyDataRegistry(it) },
    seasons: SeasonRepository = InMemorySeasonRepository(),
    pdfCache: PdfCache? = null,
    congregations: CongregationRepository = InMemoryCongregationRepository(),
    practice: PracticeRepository = InMemoryPracticeRepository(),
    pins: PracticePins = InMemoryPracticePins(),
    games: GameRepository = InMemoryGameRepository(),
    registrations: RegistrationRepository = InMemoryRegistrationRepository(congregations, history = practice),
    scores: ScoreRepository = InMemoryScoreRepository(),
    housing: HousingRepository = InMemoryHousingRepository(),
    tribes: TribeRepository = InMemoryTribeRepository(),
    testerIds: TesterIdRepository = InMemoryTesterIdRepository(),
    resets: PasswordResetRepository = InMemoryPasswordResetRepository(),
    studyMaterials: StudyMaterialRepository = InMemoryStudyMaterialRepository(),
    email: EmailService = LogOnlyEmailService(),
    clock: Clock = Clock.system(TBB_ZONE),
) {
    seedAdminFromEnv(users)

    install(ContentNegotiation) {
        json(Json { ignoreUnknownKeys = true; encodeDefaults = true })
    }
    install(CallLogging)
    install(CORS) {
        allowHeader(HttpHeaders.Authorization)
        allowHeader(HttpHeaders.ContentType)
        allowHeader(PLAYER_KEY_HEADER)
        // Downloads that need a bearer token can't be a plain <a href> — the web app fetches them and
        // saves the blob itself, which means reading the filename the server picked. Response headers
        // are hidden from cross-origin JS unless exposed, and the app is cross-origin from the API
        // (texasbiblebowl.org → api.texasbiblebowl.org), so without this the file saves unnamed.
        exposeHeader(HttpHeaders.ContentDisposition)
        HttpMethod.DefaultMethods.forEach { allowMethod(it) }
        // Production: restrict to the web app's origin(s) via ALLOWED_ORIGINS (comma-separated,
        // e.g. "https://texasbiblebowl.org"). Unset (dev/tests) stays permissive. Clients that
        // send no Origin header (the Android app, curl) are unaffected either way.
        val origins = System.getenv("ALLOWED_ORIGINS")
            ?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }
            .orEmpty()
        if (origins.isEmpty()) {
            anyHost()
        } else {
            origins.forEach { origin ->
                val scheme = origin.substringBefore("://", "https")
                val host = origin.substringAfter("://")
                allowHost(host, schemes = listOf(scheme))
            }
        }
    }
    install(StatusPages) {
        exception<Throwable> { call, cause ->
            call.application.environment.log.error("Unhandled error", cause)
            call.respond(HttpStatusCode.InternalServerError, ApiError("internal", cause.message ?: "Unexpected error"))
        }
    }
    install(Authentication) {
        jwt {
            realm = "texas-bible-bowl"
            verifier(jwt.verifier)
            validate { cred -> cred.subject?.let { JWTPrincipal(cred.payload) } }
        }
        // A child's device: its token opens that child's practice and is refused everywhere else.
        jwt(PRACTICE_AUTH) {
            realm = "texas-bible-bowl"
            verifier(jwt.practiceVerifier)
            validate { cred -> cred.subject?.let { JWTPrincipal(cred.payload) } }
        }
    }
    install(WebSockets) {
        // Often enough that a phone that has gone is soon noticed, and that nothing between here and there hangs up.
        pingPeriod = 15.seconds
        timeout = 15.seconds
        maxFrameSize = 4_096 // all anyone sends is a token or a key
    }
    install(RateLimit) {
        // Mild per-client limit on the public /generate/* endpoints (each request runs Typst, which is
        // CPU-bound).
        register(GENERATE_RATE_LIMIT) {
            rateLimiter(limit = 10, refillPeriod = 60.seconds)
            requestKey { call -> call.clientIp() }
        }
        // /auth/forgot-password sends an outbound email per request.
        register(AUTH_RATE_LIMIT) {
            rateLimiter(limit = 5, refillPeriod = 15.minutes)
            requestKey { call -> call.clientIp() }
        }
        // Switching who is practicing accepts the account password, so guessing has to be slow.
        register(PRACTICE_SWITCH_RATE_LIMIT) {
            rateLimiter(limit = 20, refillPeriod = 1.minutes)
            requestKey { call -> call.clientIp() }
        }
    }

    val retiredPractice = RetiredPractice(practice) { seasons.currentStudySet().simpleName }
    val catalogs = PracticeCatalogs(questions, clock)
    val live = LiveGames(games, GameRecords(games, practice, clock), clock, scope = this)
    launch { live.closeIdleGames() }
    launch { retiredPractice.eraseOncePerDay(clock.texasToday().toEpochDay().toInt()) }

    routing {
        get("/health") {
            call.respond(
                mapOf(
                    "status" to "ok",
                    "service" to "texas-bible-bowl",
                    "season" to seasons.current().eventScripture,
                    // Which backend build answered — the site footer's counterpart. See BuildVersion.
                    "version" to BuildVersion.current,
                ),
            )
        }
        authRoutes(users, jwt, resets, email, registrations as? PeopleRepository)
        questionRoutes(users, questions, seasons)
        studyRoutes(study, seasons)
        generateRoutes(users, questions, seasons, study, pdfCache)
        seasonRoutes(users, seasons)
        registrationRoutes(users, seasons, congregations, registrations)
        adminRegistrationRoutes(users, seasons, congregations, registrations)
        (registrations as? PeopleRepository)?.let { peopleRoutes(users, seasons, it) }
        (registrations as? PeopleRepository)?.let {
            practicePeopleRoutes(users, seasons, it, practice, pins, jwt, clock)
            practiceRoutes(
                users, seasons, it, practice, study, catalogs, clock,
                onRequest = retiredPractice::eraseOncePerDay,
            )
            gameRoutes(users, seasons, it, practice, games, live, study, catalogs, jwt, clock)
        }
        seedRoutes(users, congregations, registrations, seasons)
        housingRoutes(users, seasons, congregations, housing)
        tribeRoutes(users, seasons, tribes)
        studyMaterialRoutes(users, studyMaterials)
        scoreRoutes(users, seasons, registrations, scores, testerIds)
        testerRoutes(users, seasons, registrations, testerIds)
        userRoutes(users, congregations, registrations as? PeopleRepository, resets)
    }

    warmStudyCache(study, seasons)
}

/**
 * The address a request came from. Fly's proxy terminates the connection, so the socket's own address would lump
 * everyone together.
 */
fun ApplicationCall.clientIp(): String =
    request.headers["Fly-Client-IP"]
        ?: request.headers[HttpHeaders.XForwardedFor]?.substringBefore(',')?.trim()
        ?: request.origin.remoteHost

/**
 * When PRIME_CACHE_ON_START is set, indexes the season's [StudyData] in the background so the ESV chapter
 * cache is warm before the first study/headings or text-generated practice-test request. Cache-first, so
 * after the first successful run every restart is served from Postgres with no live ESV calls. Non-blocking
 * (won't delay health checks) and best-effort — a failure just falls back to lazy on-demand loading.
 *
 * Gated by an env flag (not on by default) so tests never trigger live ESV fetches.
 */
private fun Application.warmStudyCache(study: StudyDataRegistry?, seasons: SeasonRepository) {
    if (study == null || !study.isConfigured) return
    if (System.getenv("PRIME_CACHE_ON_START")?.toBooleanStrictOrNull() != true) return
    // Warm the current season's set — the one every first request will ask for.
    val service = study.forSet(seasons.currentStudySet()) ?: return
    launch {
        runCatching { service.studyData() }
            .onSuccess {
                environment.log.info(
                    "ESV cache primed: ${it.headings.size} headings indexed (${service.esvCallCount} live ESV calls this process)"
                )
            }
            .onFailure { environment.log.warn("ESV cache priming failed (falling back to lazy load): ${it.message}") }
    }
}

/** Optionally bootstraps a global admin from ADMIN_EMAIL / ADMIN_PASSWORD env vars on first run. */
private fun seedAdminFromEnv(users: UserRepository) {
    val email = System.getenv("ADMIN_EMAIL") ?: return
    val password = System.getenv("ADMIN_PASSWORD") ?: return
    if (users.findByEmail(email) == null) {
        users.create(
            email, "Administrator", birthdate = null, adult = true,
            passwordHash = Passwords.hash(password), roles = listOf(RoleGrant(Role.ADMIN)),
        )
    }
}
