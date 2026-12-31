# Practice and games

*Design document: what we're building, what was decided, and why. Not a build plan. Stage 1 was approved
2026-12-24; later stages each need their own design. Change this in the same pull request as anything
that changes a decision here.*

Items marked † were filled in while writing rather than chosen by Mark, and are open to change.

## 1. Why

Families drill with Kahoot, Quizlet and Blooket. Exporting and importing the material is a chore, keeping
it current is another, and none of them works quite the way we want. This brings practice and games into
the app, on material it already has.

**Priorities, in order: learning, fun, test scores.**

**What to learn, in order:** which chapter each heading is in; what happens under each heading, in broad
strokes; then the details. This order shows up everywhere below.

It has failed, even if it all works, if it becomes one more thing to maintain, or if winning depends on
tapping fast more than on knowing the text.

**Not goals:** copying those products feature for feature; coins, shops or avatars; teaching what a passage
means, which stays with parents and classes; Android versions of these screens (phones use the browser);
offline play.

## 2. Approach

Rebuild the study side around what each person knows, one memory behind every game, but reach it
gradually. New areas go in beside the current site, which stays as it is. When a new piece proves better
than an old one, the old one's links are pointed at it. The current quizzes would be first.

Rejected: only adding a Play page (the quizzes would still forget everything), and a separate games site (a
second site and login to maintain).

## 3. Stages

1. **People, memory, daily review, Progress, and solo Find the Verse.** Section 5 onward.
2. **Live classic game and coach's corner.** A shared screen plus phones, up to 30 players, joined with a
   code. Speed is a small bonus the host can turn off. Built in two halves, each with its own design: the
   [live game](live-game.md), then the coach's corner. The races in stage 4 come between them, because they replace
   something Mark makes by hand every week.
3. **Match and Put in Order.** Put in Order uses headings and events, to learn the flow of the book.
4. **Head-to-head races,** everyone at once, each at their own pace, first to 10 right in a row. [Designed
   here](race.md). A Find the Verse race with paper Bibles comes later.
5. **Stealing game.** Only a right answer earns a chest or a steal, games are timed, and nobody can be
   wiped out.
6. **Mock tests,** in the real round formats.

## 4. Decided for later stages

- **Handicap, not age brackets.** Everyone gets the same question, choices and clock. A head start comes
  from recent results. It moves slowly, is capped, is shown before the game as a number with no skill
  label, and can be turned off. New players start from the grade their birthday implies.
- **Games feed memory.** What a signed-in player misses goes into their own review. Nothing is saved for
  guests.
- **Congregations, not separate groups.†** A parent links a child to a congregation with a code, without
  registering for the event. It is one code for the whole group, shared by all of its coaches, so a new coach or a
  substitute doesn't mean joining again.
- **Several coaches per congregation,** so a substitute can host. Already possible, but only an administrator
  can add one today. A coach will be able to add and remove others.
- **Coach questions** are usable by their congregation at once, and also join the site-wide approval queue.
  If rejected there, only the congregation keeps them.
- **Schedule.** A coach enters dates and chapters once, and "studied through" moves by itself.
- **Who sees what.** Names appear only within a family or a live game. Congregations compare totals only. A
  coach sees each member's strong and weak chapters once the parent links the child; other kids never do.
  Real competition scores are untouched by any of this.

**Real round formats,** from the 2017 Acts test. Current tests are much the same, except that most recent
Power Rounds have no section for putting words in order.

| Round | Format |
|---|---|
| 1 | A quotation, often part of a verse; write chapter and verse |
| 2 | Finish the sentence; 3 choices |
| 3 | Finish the sentence; 3 choices, then "all of these" and "none of these" |
| 4, 5 | A quotation or heading; 4 neighboring chapters, then "none of these" |
| Power | Match people, places and numbers to descriptions, and adjectives to nouns |

The question bank's "Fact Finder" label came from the import. Those are general study questions, not Round 2
questions.

## 5. People and switching

- **The same people as registration,** so nobody exists twice. An adult adds a child with a name and
  birthday; the birthday gives the division. When a coach also enters that child and the parent redeems the
  coach's code, a matching name and birthday joins the two records and keeps the practice history.
- Anyone with their own account can practice as themselves.
- **The adult picks who is practicing, and the device then opens only that child's practice.** This keeps
  brothers and sisters out of each other's. The server enforces it with a pass that works for nothing else.
- **Switching takes a 4-digit PIN** the adult chooses. After five wrong PINs only the account password works.
  The adult's own account pages always take the password.
- Screens and games show first names only.

## 6. Daily review

- **20 questions a day,** from chapters up to "studied through". Up to 15 are due, weakest first; the rest
  are new. If one kind runs short the other fills in, and a shorter review still counts.
- **Fewer new questions when falling behind.†** When more than 15 due questions aren't strong yet, a day has up
  to 18 due and as few as 2 new.
  Without this, someone right 60% of the time gets new questions faster than any can become strong: a
  simulated season ended at 0% in every chapter. With it, chapters averaged 78%.
- **New material follows the learning order** across every studied chapter, latest chapter first within a kind.
- **New details pause at 10 per chapter** until every studied chapter has its fill in the blank. Otherwise
  about 1,600 detail questions would come before the first blank.
- A missed question comes back later in the same review, up to twice. Only the first answer counts toward
  memory.
- What's overdue beyond 20 waits, and the page never shows a growing backlog.

| Kind | Question | Remembered for |
|---|---|---|
| Heading | Which chapter is this heading in? Choices at first, typed after two right | Each heading |
| What happens | Which heading does this event, or this verse, belong under? | Each heading |
| Detail | A question from the bank, as written | Each question |
| Fill in the blank | A verse with one word missing, four choices | Each verse |

- **What happens** uses short event descriptions in plain words, two or three per heading. They are drafted
  from the ESV text with references, and Mark approves the list. A heading without any uses a verse.
- **Fill in the blank** takes its word from the app's word lists or the words that appear only once. Wrong
  choices come from the same list. Names for God are never the missing word,† because "God" and "the Lord"
  are often equally good answers.

## 7. Memory, progress and streak

- **Levels 0 to 5.** Right when due goes up one; right early changes nothing; wrong goes back to 0. Levels 1
  to 5 return in 1, 2, 5, 10 and 21 days. **Strong is level 3,** meaning right on three separate days.
- **A chapter fills by how much is strong,** weighted by what matters most:† headings 40%, what happens 30%,
  details 20%, fill in the blank 10%. Headings and what happens need everything in the chapter; details need
  10 and blanks need 5.
- **Daily reviews alone won't always fill every chapter.** In a simulated 140 days with all of Acts open, someone
  right 90% of the time filled nearly everything. At 80%, only some of the blanks were missing. At 60%, headings
  and events were nearly all strong, with about half of the details and no blanks. "Practice this" on a
  chapter covers the rest.
- **Streak:** days practiced. One missed day in a Sunday-to-Saturday week is forgiven; a second ends it. Days
  run on Central time.
- An adult sees everyone on their account. A child sees only themselves.

## 8. Find the Verse

- Ten quotations found in a **paper Bible,** typing chapter and verse. The clock counts up beside the real
  test's pace, 40 in 25 minutes, and never cuts anyone off.
- **Never a quotation whose wording appears more than once** in the year's material, even inside another
  verse. Printed Round 1 tests follow the same rule. This is the one exception to the rule that repeats are
  kept and every place accepted.
- It doesn't affect the daily review, because looking something up is a different skill from remembering it.

## 9. Question statistics

Each question keeps totals: times asked, times right, and time taken, by division and with no names. First tries
are counted separately, because a question everyone has seen six times looks easy. They will sort easy,
medium and difficult once there are enough answers to trust. A first try is the first time someone meets that
heading or question in any form, so typed headings, which come later, have none.

## 10. Limits that must hold

- **ESV licence:** at most 20 verses per request, signed-in accounts only, and the text stays on the server. The one
  exception: a live game shows guests one verse at a time, when a question is built from it.
- **Any season's book:** chapters come from the study set, never "1 to N".
- **Nothing kept without a use.** A person's practice history is erased 60 days after the app moves to the next
  book; the delay protects against changing the setting by mistake. Question totals and the handicap
  number stay.
- **Children's information:** an adult enters it, and under-13s still can't have accounts. We keep name, birthday,
  chapter studied through and results. Registrars can look up the names and birthdays, not the results.
  Deleting an account erases practice for everyone on it, except a teen who still has their own account. A coach
  can't remove a child from a parent's account.† The privacy page changes in the same release.
- **Launch setting:** Off (administrators only), By link (any signed-in account, but in no menu), or On.

**Open:** the children's privacy rule (COPPA) appears to exempt most nonprofits, but someone qualified should
confirm it.
