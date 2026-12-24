# Practice and games: roadmap, and the design for stage 1

*Status: Mark approved stage 1 on 2026-12-24. Nothing here is built yet. Later stages each need their own design.*

"Decided" means Mark chose it. "My call" means it was filled in while writing and is open to change.

## Why

Mark drills his kids on Bible Bowl with Kahoot, Quizlet and Blooket. Exporting and importing the
material is a chore, keeping it current is another, and none of the three works quite the way he
wants. This replaces them with practice and games inside the TBB app, on material the app already has.

The order of priorities is decided: **learning first, fun second, test scores third.**

So is the order in which to learn the book:

1. **Which chapter each heading is in.** This matters most.
2. **What happens under each heading,** in broad strokes.
3. **The details.**

## Goals

- The app remembers what each person knows and brings back what they are weak on.
- Kids get the games they already like: classic Kahoot-style, head-to-head races, stealing, and Match.
- No exporting, importing or keeping copies in step.
- It works for 3rd grade through adult, in any season's book.

## Not goals

- Copying Kahoot, Quizlet or Blooket feature for feature.
- Coins, shops or avatars.
- Teaching what a passage means. That stays with parents and classes.
- Android versions of the new screens. Web comes first; phones use the browser.
- Offline play. ESV text stays on the server.

It has failed, even if it all works, if it becomes one more thing Mark has to maintain, or if winning
depends on tapping fast more than on knowing the text.

## Approaches considered

| | What it is | Trade-off |
|---|---|---|
| A | Add a Play page to today's app | Least work, but the current quizzes would still forget everything |
| B | Rebuild the study side around each person | One shared memory behind every game, but the quiz screens get replaced |
| C | A separate games site | Total freedom, but a second site and login to maintain |

**Decided: B, reached gradually from A.** New areas go in beside the current site, which stays as it
is. When Mark judges a new piece better than the old one, the old one's links are pointed at it. The
current quizzes would be first.

## Where it ends up

- **Today:** the daily review.
- **Play:** live games and solo games.
- **Progress:** what each person knows, chapter by chapter.
- **Library:** everything on the study pages now, still open without signing in.
- **Coach's corner:** host a practice, see what the kids are weak on, add questions, set the schedule.

## Stages

Each stage gets its own design and approval before it is built.

1. **People, memory, daily review, Progress, and solo Find the Verse.** Designed below.
2. **Live classic game and coach's corner.** A shared screen plus phones, up to 30 players, joined with
   a code. Speed is a small bonus the host can turn off.
3. **Match and Put in Order.** Put in Order uses headings and events, to learn the flow of the book.
4. **Head-to-head races,** one-on-one or teams, each player at their own pace, first to 10 right. A
   missed question comes back before you can finish. Includes a Find the Verse race with paper Bibles.
5. **Stealing game.** Only a right answer earns a chest or a steal, games are timed, and nobody can be
   wiped out.
6. **Mock tests,** in the real round formats.

### Decided for later stages

- **Handicap.** Everyone gets the same question, choices and clock. A head start comes from recent
  results, not age. It moves slowly, is capped, is shown to everyone before the game as a number with no
  skill label, and can be turned off. New players start from the grade their birthday implies.
- **Group games feed memory.** What someone signed in to practice misses goes into their own review. Nothing
  is saved for guests.
- **Congregations, not separate groups** (my call, following Mark's point that people should be the same
  as in registration). Coach's corner uses the congregations and coaches the app already has. A parent
  links a child to a congregation with a code, without registering for the event.
- **Several coaches per congregation.** The app already allows it, but only an administrator can add one.
  A coach will be able to add another, so a substitute can host a practice, and remove them again.
- **Coach questions.** A coach's new question is usable by their congregation at once, and also joins the
  site-wide approval queue. If it is rejected there, only the congregation keeps it.
- **Schedule.** A coach enters dates and chapters once. "Studied through" then moves by itself.
- **Who sees what.** Names appear only within a family or a live game. Congregations compare totals
  only. A coach sees each member's strong and weak chapters once the parent links the child; other kids
  never do. Real competition scores are untouched by any of this.

### What the real rounds look like

The 2017 Acts test posted under Practice Tests shows the formats. Mark confirms current tests are much the
same, except that most recent Power Rounds have had no section for putting words in order.

| Round | Format in 2017 |
|---|---|
| 1 | A quotation, often part of a verse; write chapter and verse |
| 2 | Finish the sentence; 3 choices |
| 3 | Finish the sentence; 3 choices, then "all of these" and "none of these" |
| 4, 5 | A quotation or heading; 4 neighboring chapters, then "none of these" |
| Power | Match people, places and numbers to descriptions, and adjectives to nouns |

So **Match drills the Power Round directly.** The question bank's "Fact Finder" label came from the
import and does not mean its questions are in Round 2 form. Stage 1 treats them all as general detail
questions.

---

# Stage 1

## What people see

```
TODAY       Sam      streak: 4 days      [Switch person]
            15 to review · 5 new                [Start]
            Studied through chapter 9 ▾
            Find the Verse (get your Bible)     [Start]

PROGRESS    Ch 1 ████  2 ███░  3 ██░░  4 ░░░░ ...
            Chapter 3
              Headings          2 of 2
              What happens      1 of 2
              Details           4 of 10
              Fill in the blank 0 of 5          [Practice this]
```

### People, and keeping kids out of each other's practice

- Practice uses **the same people as registration.** A signed-in adult adds a child with a name and
  birthday, or sees children already on their account. The birthday gives the division, which is shown.
- Anyone with their own account can practice as themselves without adding anyone.
- **The adult picks who is practicing.** The device then belongs to that child: it can open that child's
  practice and nothing else, not the other children and not the adult's account pages.
- **Switching to someone else takes a 4-digit PIN** that the adult chooses the first time they hand over a
  device. The account password also works, and resets a forgotten PIN. After five wrong PINs only the
  password works. Returning to the adult's own account pages always takes the password.
- The server enforces this, not just the screen: a child's device holds a pass that works only for that
  child's practice.
- A child on their own tablet is set up once and stays signed in as themselves.
- Screens and games show the first name only.
- A child too young to compete can still practice; no division is shown.
- An adult can erase a child's practice history. A child who was never registered can be removed entirely.

### Daily review

- **20 questions**, only from chapters up to "studied through", which a parent or the kid sets. It is
  asked for before the first review.
- Up to 15 are due for review, weakest first. The rest are new. If there aren't enough of one kind, the
  other fills in. If there are fewer than 20 altogether, the session is shorter and still counts.
- **New material follows the learning order across the whole book so far:** every studied chapter's
  headings come before any "what happens", and those before details, then fill in the blank. Within a
  kind, the most recently studied chapter comes first.
- A chapter's new details stop at the 10 it needs until every studied chapter has its fill in the blank.
  Otherwise all 1,647 details would come before the first blank.
- A missed question shows the right answer and its reference, then comes back later in the same
  session, up to twice. Only the first answer counts toward memory.
- Leaving partway keeps every answer. Coming back the same day picks up where you left off.
- Overdue questions beyond 20 wait. The page never shows a growing backlog.

| Kind | Question | What is remembered |
|---|---|---|
| Heading | Which chapter is this heading in? | Each heading |
| What happens | Which heading does this event, or this verse, belong under? | Each heading |
| Detail | A question from the bank, as written | Each question |
| Fill in the blank | A verse with one word missing, four choices | Each verse |

**What happens** replaces what earlier drafts called "Place". It uses short event descriptions in plain
words, two or three for each of the 85 headings. They don't exist yet: they get drafted from the ESV text
with verse references, and Mark approves the whole list before any are used. Until a heading has some, it
shows a verse from that section instead, so this doesn't hold up the rest of stage 1.

Heading questions start as multiple choice. Once someone has been right twice, they type the chapter.

**Fill in the blank,** for example (Acts 9:43, ESV):

> And he stayed in ______ for many days with one Simon, a tanner.

The missing word is a name, place, number or other word from the app's word lists, or a word that
appears only once in the book. Wrong choices come from the same list and are never another word in that
verse. A verse with no suitable word is not used. Names for God are never the missing word, because "God"
and "the Lord" are often equally good answers.

### Memory

Every remembered item has a level from 0 (new, or just missed) to 5.

- Right when it is due: up one level. Right before it is due: no change.
- Wrong at any time: back to level 0, and due again tomorrow.
- After levels 1 to 5 it comes back in 1, 2, 5, 10 and 21 days.
- **Strong** means level 3 or higher: right on three separate days.

### Progress

- One box per chapter. It fills by how much is strong, weighted toward what matters most: headings 40%,
  what happens 30%, details 20%, fill in the blank 10% (my call).
- Headings and what happens count everything in the chapter. Details need 10 strong questions and fill
  in the blank needs 5 strong verses, or all of them if the chapter has fewer.
- For Acts those targets come to 590 items. **Daily reviews alone will not fill every chapter.** In a
  simulated 91 days from January 1, with all of Acts open from the start, someone right 90% of the time
  made nearly every heading, event and detail target strong, but almost no blanks. At 80%, headings and
  events were still nearly all strong, but only about a quarter of the details. So what matters most
  gets learned either way, and **Practice this** covers the rest.
- **Practice this** starts up to 20 questions from that one chapter. They count toward memory, not
  toward the streak.
- An adult sees everyone on their account. A child sees only themselves. Nobody else sees any.

### Streak

- Finishing one daily review counts the day. Days run on Central time.
- One missed day in a Sunday-to-Saturday week is forgiven. A second one that week ends the streak.
- The number shown is days practiced, not days elapsed.

### Find the Verse

- Ten quotations, one at a time, found in a **paper Bible**. Type the chapter and verse.
- Quotations are chosen the way the app's Round 1 practice tests choose them, from studied chapters.
- **Never a quotation whose wording appears more than once** in the year's material, including inside
  another verse. This is a decided exception to the project's rule that repeats are kept; the project
  notes get updated to say so. Printed Round 1 tests follow the same rule. Today they ask a repeated
  quotation once and accept every verse it appears in.
- A clock counts up beside the real test's pace: 40 in 25 minutes, or about 38 seconds each. It never
  cuts anyone off.
- It keeps the score and average time of each run, shown on Progress. It does not affect the daily
  review, because looking something up is a different skill from remembering it.

### Question statistics

- Every answer also adds to running totals for that question: times asked, times right, and time taken.
- **First tries are counted separately.** A question can look easy only because everyone has seen it six
  times, so first tries are what will sort easy, medium and difficult.
- Totals are kept by division, since hard for 3rd grade is not hard for adults.
- They hold no names. Stage 1 only collects them; the difficulty labels come later, once there are enough
  answers to trust.

## Rules that must hold

- **Repeated wording,** everywhere but Find the Verse: a repeated heading or verse is asked once, every
  place counts as right, no other right place is offered as a wrong choice, and all places are shown.
- **ESV licence:** these screens get text only for the questions being asked, never more than 20 verses
  per request, and only for signed-in accounts.
- **Any season's book:** chapters come from the study set, never from "1 to N". Next year's book starts
  fresh.
- **Nothing kept without a use:** a person's practice history is erased 60 days after the app moves to the
  next book. The delay protects against changing the setting by mistake. Question totals stay, and so
  will the one handicap number once stage 2 adds it.
- **Changed questions:** a bank question that is no longer approved is skipped and stops counting.
- **Ownership:** on every request, the server checks that the person belongs to the account, or is the one
  the child's device is set to.

## Children's information

- An adult enters it, from their own account. Under-13s still cannot have accounts.
- Stored: name, birthday, chapter studied through, and practice results. Nothing else is asked for.
- Event registrars can already look up people by name, so they will be able to see the names and birthdays
  of children added for practice. They cannot see practice results.
- Deleting an account, by its owner or by an administrator, erases the practice history of everyone on it.
  Children who were never registered are deleted with it; registered ones stay as event records, as now.
- The privacy page changes in the same release: what is stored, who sees it, how to delete it, and that
  the device remembers who is practicing.

## Turning it on

A season setting with three positions (my call, because Mark's group has to use it before everyone):

- **Off:** only administrators can open it, as registration works now.
- **By link:** any signed-in account can open it, but no menu shows it.
- **On:** it appears in the account menu and on the study page.

## How it gets built

Decided: web only. The rest are my calls.

- **People come from the existing people records.** Practice reaches them without turning registration on.
- **No duplicate children.** Coaches' rosters only recognize people their congregation has registered
  before, so a coach could enter a child whose parent already added them. When the parent uses the coach's
  code and the name and birthday match, the two records become one and keep the practice history. The
  existing tool for merging two people carries practice history across as well.
- **Five tables, in one new migration:** practice settings per person, items remembered, sessions, Find the
  Verse runs, and question totals. The PIN is stored on the account the way passwords are. Each has an
  in-memory and a Postgres version, like the existing ones.
- **Event descriptions are a file in the project,** like the study guide, so Mark reviews them in a pull
  request.
- **The rules are plain shared code** with no screen or database in them: levels and due dates, choosing
  a session, the streak, and chapter progress. They take the date as an input so tests can set it. The
  later games reuse them.
- **The server chooses sessions and keeps the levels.** The browser checks each answer, so feedback is
  instant, and sends it right away. A failed send is retried without stopping the session.
- **Asking and answering reuses the current quiz code** where it fits: chapter typing, answer sounds,
  keyboard shortcuts and the note about repeated wording.
- **Existing quizzes, study pages and links do not change.**

## How we'll know it works

- The shared rules have tests for each number above, including week boundaries, repeated wording, short
  sessions and a study set with several books.
- Server tests cover ownership, a child's device being refused everything else, the PIN limit, joining
  duplicate children, the setting's three positions, resuming a session, and both ways of deleting an
  account.
- Checked in a real browser at phone and laptop sizes, using only the keyboard as well as touch.
- Tried on staging by Mark's kids before "By link" is used in production.

## Left to the builder

Screen layout and wording within the site's current look, address names, table and column names, and how
wrong choices are picked within the rules above.

## Still open

- The children's privacy rule appears to exempt most nonprofits, but someone qualified should confirm it.
