package net.markdrew.biblebowl.web.screens

import kotlinx.coroutines.launch
import net.markdrew.biblebowl.api.EventSiteDto
import net.markdrew.biblebowl.api.FeatureAccess
import net.markdrew.biblebowl.api.SeasonDto
import net.markdrew.biblebowl.model.StandardStudySet
import net.markdrew.biblebowl.web.Session
import net.markdrew.biblebowl.web.Shell
import net.markdrew.biblebowl.web.child
import net.markdrew.biblebowl.web.clear
import net.markdrew.biblebowl.web.onClick
import net.markdrew.biblebowl.web.ui.chipRow
import net.markdrew.biblebowl.web.ui.optionSwitch
import org.w3c.dom.Element
import org.w3c.dom.HTMLButtonElement
import org.w3c.dom.HTMLElement
import org.w3c.dom.HTMLInputElement
import org.w3c.dom.HTMLOptionElement
import org.w3c.dom.HTMLSelectElement
import org.w3c.dom.HTMLTextAreaElement

/**
 * Season parameters editor (docs/gui-redesign.md §5G) for SEASON_MANAGE holders. Saves are live
 * immediately on both halves: the app re-reads the session season and the static site's params.js
 * patches its spans on the next page view. Entering a new event year starts the next season
 * (the prior year's record becomes history).
 *
 * The study material is picked from the standard 10-year rotation ([StandardStudySet]) — the
 * display name, book code, and chapter count all derive from the chosen set, which may span
 * several books (Joshua/Judges/Ruth) or partial chapters of multiple books (Life of Moses).
 */
object AdminSeasonScreen {

    private val MONTH_NAMES = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December",
    )

    private var draft: SeasonDto = Session.season
    private var message: String? = null
    private var isError = false

    /** Shows/hides the unsaved-changes hint; bound to the current render's DOM in [render]. */
    private var refreshDirty: () -> Unit = {}

    fun render(container: HTMLElement) {
        draft = Session.season
        // Everything on this page is a draft until "Save season" — guard against silently
        // losing edits (an added site looks saved but isn't until the form is submitted).
        Shell.unsavedChanges = { draft != Session.season }
        container.child("h1", "page-title", "Season settings")
        container.child(
            "p", "text-muted",
            "These values drive the public site and the app (dates, fees, the study material). " +
                "Saving is live immediately. A new event year starts the next season.",
        )

        val form = container.child("form")
        form.field("Event year (e.g. 2027)", draft.eventYear.toString()) {
            draft = draft.copy(eventYear = it.trim().toIntOrNull() ?: draft.eventYear)
        }
        form.field("Event dates (e.g. April 2–4)", draft.eventDateRange) { draft = draft.copy(eventDateRange = it) }
        form.field("Theme (TBD hides it)", draft.eventTheme) { draft = draft.copy(eventTheme = it) }
        form.studySetSelect()
        form.sitesEditor()
        // The volunteer positions adult guests can sign up for during registration (backlog F2).
        form.field(
            "Volunteer positions, comma-separated (offered to adult guests during registration)",
            draft.volunteerPositions.joinToString(", "),
        ) {
            draft = draft.copy(volunteerPositions = it.split(",").map(String::trim).filter(String::isNotEmpty))
        }
        form.dateField("Registration opens (blank = not announced)", draft.registrationOpensOn) {
            draft = draft.copy(registrationOpensOn = it)
        }
        form.dateField("Registration closes (last day to register)", draft.registrationClosesOn) {
            draft = draft.copy(registrationClosesOn = it)
        }
        form.monthDayField("Grade cutoff — ages on this month/day map to grades (blank = Sept 1 before the event)", draft.gradeCutoffDate) {
            draft = draft.copy(gradeCutoffDate = it)
        }
        form.field("Scholarship deadline", draft.scholarshipDeadline) { draft = draft.copy(scholarshipDeadline = it) }
        form.dollarField("Fee — contestant age 9+ (t-shirt included)", draft.priceContestantCents) {
            draft = draft.copy(priceContestantCents = it)
        }
        form.dollarField("Fee — guest/volunteer age 9+ (t-shirt included)", draft.priceVolunteerCents) {
            draft = draft.copy(priceVolunteerCents = it)
        }
        form.dollarField("Fee — ages 3–8, contestant or guest (under-3s attend free)", draft.priceChildCents) { draft = draft.copy(priceChildCents = it) }
        form.dollarField("Fee — extra t-shirt", draft.priceTshirtCents) { draft = draft.copy(priceTshirtCents = it) }
        form.optionSwitch("Fees are tentative (shows a \"subject to change\" note)", draft.feesTentative) {
            draft = draft.copy(feesTentative = it)
        }
        // Feature launch switches: both areas deploy dark and stay hidden (UI) + blocked (API)
        // until flipped here. Global admins always see them, marked "hidden until launch".
        form.child("h5", "mt-4", "Feature launch")
        form.child(
            "p", "text-muted",
            "Off = the area is invisible and its API is disabled for everyone but admins, " +
                "who can still open it to test before launch.",
        )
        form.optionSwitch("Registration is live (coach registration, claim codes, registration desk)", draft.registrationEnabled) {
            draft = draft.copy(registrationEnabled = it)
        }
        form.optionSwitch("Scoring is live (grading desk, standings, My Scores)", draft.gradingEnabled) {
            draft = draft.copy(gradingEnabled = it)
        }
        form.accessChips("Practice", { draft.practiceAccess }) { draft = draft.copy(practiceAccess = it) }
        form.accessChips("Live games", { draft.liveGameAccess }) { draft = draft.copy(liveGameAccess = it) }
        form.child(
            "div", "form-text mb-3",
            "Off: only administrators can open it. By link: anyone with an account " +
                "who has the link can open it, but it isn't in any menu. On: it's in the menus too. For live games " +
                "this is who can host: anyone with a game's code can always join it.",
        )

        form.field("Prior-year scholarship total", draft.scholarshipAmount) { draft = draft.copy(scholarshipAmount = it) }
        form.field("TBB scholarship", draft.tbbScholarshipAmount) { draft = draft.copy(tbbScholarshipAmount = it) }
        form.field("Mary Orbison scholarship", draft.maryOrbisonAmount) { draft = draft.copy(maryOrbisonAmount = it) }
        form.field("Paul Hendrickson scholarship", draft.paulHendricksonAmount) {
            draft = draft.copy(paulHendricksonAmount = it)
        }
        form.textAreaField("TBB scholarship essay prompt", draft.tbbScholarshipEssayPrompt) {
            draft = draft.copy(tbbScholarshipEssayPrompt = it)
        }

        val dirtyHint = form.child(
            "div", "alert alert-warning py-1 px-2 small mb-2 d-none",
            "Unsaved changes — click \"Save season\" below to apply them.",
        )
        refreshDirty = { dirtyHint.classList.toggle("d-none", draft == Session.season) }
        // Text/date/select edits bubble here; the sites editor's add/remove buttons don't fire
        // input events, so their click handlers call refreshDirty() directly.
        form.addEventListener("input", { refreshDirty() })
        form.addEventListener("change", { refreshDirty() })

        val save = form.child("button", "btn btn-primary w-100 mt-2", "Save season") {
            setAttribute("type", "submit")
        } as HTMLButtonElement
        val messageSlot = form.child("div")
        message?.let {
            messageSlot.child("p", (if (isError) "text-danger" else "tbb-gold fw-semibold") + " mt-3 mb-0", it)
        }

        form.addEventListener("submit", { event ->
            event.preventDefault()
            if (draft.eventYear < 2000) return@addEventListener
            save.disabled = true
            message = null
            messageSlot.clear()
            Shell.scope.launch {
                try {
                    val saved = Session.api.updateSeason(draft)
                    isError = false
                    message = "Saved — live on the site and app."
                    Session.seasonSaved(saved) // re-renders every screen, including this one + message
                } catch (e: Throwable) {
                    isError = true
                    message = "Save failed: ${e.message}"
                    save.disabled = false
                    messageSlot.clear()
                    messageSlot.child("p", "text-danger mt-3 mb-0", message!!)
                }
            }
        })

        maintenanceCard(container)
    }

    private fun maintenanceCard(container: Element) {
        container.child("div", "card section-card mt-4") {
            child("div", "card-body") {
                child("h5", "card-title", "Maintenance")
                child(
                    "p", "text-muted",
                    "Drops the server's compiled-PDF cache so every study document regenerates on its " +
                        "next download — for after a generation-code change (season and word-list " +
                        "changes invalidate on their own).",
                )
                clearPdfCacheButton(this)
            }
        }
    }

    private fun clearPdfCacheButton(container: Element) {
        val button = container.child("button", "btn btn-outline-primary", "Clear PDF cache") {
            setAttribute("type", "button")
        } as HTMLButtonElement
        val messageSlot = container.child("div")
        button.addEventListener("click", {
            button.disabled = true
            messageSlot.clear()
            Shell.scope.launch {
                try {
                    val cleared = Session.api.clearPdfCache().cleared
                    messageSlot.child(
                        "p", "tbb-gold fw-semibold mt-2 mb-0",
                        "Cleared $cleared cached PDF(s) — next downloads regenerate.",
                    )
                } catch (e: Throwable) {
                    messageSlot.child("p", "text-danger mt-2 mb-0", "Clear failed: ${e.message}")
                } finally {
                    button.disabled = false
                }
            }
        })
    }

    private fun Element.field(label: String, value: String, onChange: (String) -> Unit) {
        child("div", "mb-3") {
            child("label", "form-label", label)
            val input = child("input", "form-control") as HTMLInputElement
            input.value = value
            input.addEventListener("input", { onChange(input.value) })
        }
    }

    /** Multi-line text field, for longer prose like the scholarship essay prompt. */
    private fun Element.textAreaField(label: String, value: String, onChange: (String) -> Unit) {
        child("div", "mb-3") {
            child("label", "form-label", label)
            val input = child("textarea", "form-control") as HTMLTextAreaElement
            input.rows = 3
            input.value = value
            input.addEventListener("input", { onChange(input.value) })
        }
    }

    /** ISO-date field via the browser's date picker; blank ↔ null. */
    private fun Element.dateField(label: String, value: String?, onChange: (String?) -> Unit) {
        child("div", "mb-3") {
            child("label", "form-label", label)
            val input = child("input", "form-control") as HTMLInputElement
            input.type = "date"
            input.value = value ?: ""
            input.addEventListener("input", { onChange(input.value.ifBlank { null }) })
        }
    }

    /**
     * Month + day picker stored as "MM-DD" (the year is implied by the season, so it isn't asked
     * for). Both parts blank ↔ null (falls back to the default cutoff). A legacy full-ISO value is
     * shown by its month/day; the year is dropped on the next save.
     */
    private fun Element.monthDayField(label: String, value: String?, onChange: (String?) -> Unit) {
        // Reuse the same MM-DD parse as the server: last two dash-parts are month, day.
        val parts = value?.split('-')?.filter(String::isNotBlank).orEmpty()
        val initialMonth = parts.getOrNull(parts.size - 2)?.toIntOrNull()?.takeIf { it in 1..12 }
        val initialDay = parts.getOrNull(parts.size - 1)?.toIntOrNull()?.takeIf { it in 1..31 }
        child("div", "mb-3") {
            child("label", "form-label", label)
            val group = child("div", "input-group")
            val month = group.child("select", "form-select") as HTMLSelectElement
            (month.child("option", text = "Month") as HTMLOptionElement).value = ""
            MONTH_NAMES.forEachIndexed { i, name ->
                val option = month.child("option", text = name) as HTMLOptionElement
                option.value = (i + 1).toString()
                if (i + 1 == initialMonth) option.selected = true
            }
            val day = group.child("input", "form-control") as HTMLInputElement
            day.type = "number"
            day.min = "1"
            day.max = "31"
            day.placeholder = "Day"
            day.value = initialDay?.toString() ?: ""
            fun emit() {
                val m = month.value.toIntOrNull()
                val d = day.value.toIntOrNull()?.takeIf { it in 1..31 }
                onChange(if (m == null || d == null) null else "${m.toString().padStart(2, '0')}-${d.toString().padStart(2, '0')}")
            }
            month.addEventListener("change", { emit() })
            day.addEventListener("input", { emit() })
        }
    }

    /** Dollar-amount field stored as integer cents; blank ↔ null (TBD). */
    private fun Element.dollarField(label: String, cents: Int?, onChange: (Int?) -> Unit) {
        child("div", "mb-3") {
            child("label", "form-label", label)
            val group = child("div", "input-group")
            group.child("span", "input-group-text", "$")
            val input = group.child("input", "form-control") as HTMLInputElement
            input.type = "number"
            input.min = "0"
            input.step = "0.01"
            input.placeholder = "TBD"
            input.value = cents?.let { c -> if (c % 100 == 0) "${c / 100}" else "${c / 100.0}" } ?: ""
            input.addEventListener("input", {
                val dollars = input.value.toDoubleOrNull()
                onChange(if (dollars == null || dollars < 0) null else (dollars * 100 + 0.5).toInt())
            })
        }
    }

    /**
     * Event locations editor (item F6). A site's id is generated once and survives renames, so
     * registrations stay pinned when an admin fixes a name; removing a site un-pins any
     * congregation that chose it (they're asked to pick again before submitting).
     */
    private fun Element.sitesEditor() {
        child("div", "mb-3") {
            child("label", "form-label", "Event sites")
            child(
                "div", "form-text mb-2",
                "With one site there's nothing to pick during registration; with two or more, each " +
                    "congregation chooses its site. Removing a site un-pins congregations that chose it. " +
                    "Sites carry over from season to season until changed here.",
            )
            val list = child("div")
            fun renderSites() {
                list.clear()
                draft.sites.forEachIndexed { i, site ->
                    list.child("div", "d-flex flex-wrap gap-2 mb-2") {
                        val name = child("input", "form-control w-auto") as HTMLInputElement
                        name.value = site.name
                        name.setAttribute("placeholder", "Site name")
                        name.addEventListener("input", {
                            draft = draft.copy(
                                sites = draft.sites.mapIndexed { j, s -> if (j == i) s.copy(name = name.value) else s },
                            )
                        })
                        val address = child("input", "form-control w-auto flex-grow-1") as HTMLInputElement
                        address.value = site.address
                        address.setAttribute("placeholder", "Address (optional)")
                        address.addEventListener("input", {
                            draft = draft.copy(
                                sites = draft.sites.mapIndexed { j, s -> if (j == i) s.copy(address = address.value) else s },
                            )
                        })
                        child("button", "btn btn-outline-danger", "Remove") {
                            setAttribute("type", "button")
                            onClick {
                                draft = draft.copy(sites = draft.sites.filterIndexed { j, _ -> j != i })
                                renderSites()
                                refreshDirty()
                            }
                        }
                    }
                }
                list.child("button", "btn btn-outline-primary btn-sm", "Add site") {
                    setAttribute("type", "button")
                    onClick {
                        // Blank id: the server assigns the slug of the name on save (stable
                        // across renames), keeping site ids aligned with the workbook seed's.
                        draft = draft.copy(sites = draft.sites + EventSiteDto("", ""))
                        renderSites()
                        refreshDirty()
                    }
                }
            }
            renderSites()
        }
    }

    /** For a feature that launches in three steps rather than two, so families can try it before it's in the menus. */
    private fun Element.accessChips(label: String, current: () -> FeatureAccess, save: (FeatureAccess) -> Unit) {
        child("div", "mt-2") {
            child("label", "form-label mb-1", label)
            val chips = child("div")
            fun renderChips() {
                chips.clear()
                val options = listOf("Off" to FeatureAccess.OFF, "By link" to FeatureAccess.BY_LINK, "On" to FeatureAccess.ON)
                chips.chipRow(options, current()) {
                    save(it)
                    renderChips()
                    refreshDirty()
                }
            }
            renderChips()
        }
    }

    /** Dropdown over the standard 10-year rotation; shows each set's name and chapter count. */
    private fun Element.studySetSelect() {
        child("div", "mb-3") {
            child("label", "form-label", "Study material")
            val select = child("select", "form-select") as HTMLSelectElement
            StandardStudySet.entries.forEach { standard ->
                val option = select.child("option", text = "${standard.set.name} (${standard.set.chapterCount} chapters)")
                    as HTMLOptionElement
                option.value = standard.set.simpleName
                if (standard.set.simpleName == (StandardStudySet.parseOrNull(draft.studySet) ?: StandardStudySet.DEFAULT).simpleName) {
                    option.selected = true
                }
            }
            select.addEventListener("change", {
                val set = StandardStudySet.parse(select.value)
                draft = draft.copy(
                    studySet = set.simpleName,
                    eventScripture = set.name,
                    bookCode = set.chapterRanges.first().start.book.name,
                    chapterCount = set.chapterCount,
                )
            })
        }
    }
}
