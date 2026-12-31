# Live game

*Design document for the first half of stage 2 in [practice-and-games.md](practice-and-games.md): what we're building,
what was decided, and why. Not a build plan. Approved 2026-12-29. Change this in the same pull request as anything
that changes a decision here.*

Items marked † were filled in while writing rather than chosen by Mark, and are open to change.

## 1. Why

Mark drills a group with Kahoot. The kids love the competition, the music and the podium. Preparing one means
exporting questions and importing them somewhere else, and what a kid gets wrong is forgotten when the game ends.

This is that game inside the app: no preparation beyond typing this week's reading, time to talk about each
answer, and misses that come back in each child's daily review.

**Priorities, in order: learning, fun, test scores.**

**It works if** a host can start a game in under a minute, a group discusses answers and still asks to play again, and
a child who missed a question on Wednesday meets it again in Thursday's review.

**It has failed if** speed or luck beats knowing the text, a child is embarrassed in front of the group, or hosting
takes preparation.

**Not in this half of stage 2:** the coach's corner (a group's weak chapters, the schedule, coach questions, linking
children to a congregation, managing coaches), which gets its own design next. Also not: races, stealing, Match,
Android screens (phones use the browser), a separate remote control for the host, or playing without a big screen.

## 2. Approaches

| | Good | Bad |
|---|---|---|
| **A. A live connection to our own server (chosen)** | Every screen changes at once; nothing new to pay for or maintain; children's names stay on our server | The app's first live connection, so reconnecting needs careful work and testing |
| B. Each phone asks our server for changes every second | Simpler; dropped signals mostly fix themselves | Screens up to a second apart in one room; steady load on a small server |
| C. A live-messaging company | The hardest part is already built | Children's names pass through another company; another account to keep up |

Mark chose A. A device that can't hold the live connection uses B's method on its own, because some Wi-Fi blocks live
connections.

## 3. Hosting

- **Any signed-in adult can host,†** at home or in class. No coach role is needed.
- The host enters **this week's reading once,** as verses. Each kind of question then asks about one of three things:
  **this week** (the reading), **cumulative** (the first verse of the set through the end of the reading) or the
  **entire study set.** There is nothing else to set for a kind. At first:

| Kind | Asks about | On |
|---|---|---|
| Chapter headings | Cumulative | Yes |
| What happens | Cumulative † | Yes |
| Study guide questions | This week | Yes |
| Fill in the blank | This week † | No |

```
 This week's reading:   Acts  9:1  to  9:31

 [✓] Chapter headings
     Given a chapter heading, select the chapter in which it begins.
     ( This week ) (•Cumulative•) ( Entire study set )   Acts 1–9
 ...
 Questions:  20        Extra points for speed: on
 Pace: Wait for me     Head starts: on

 [Preview questions]                 [Start]
```

- The host can tick any mix of kinds. Each says in a line what it asks, and so do the speed points and head starts.
  Headings and what happens use whole chapters even when the reading stops partway through one.
- **Order:** headings, then what happens, then details, then fill in the blank.
- **How many of each:†** an even split, with any extra going to the earlier kinds. If one kind runs short, the others
  fill in. If there aren't enough altogether, the page says how many there are and the game is shorter.
- **Which ones:†** random within the range, choosing first what this host's last two games didn't ask.
- A study guide question counts as read when its first verse is in the range. One with no verse is used only when its
  whole chapter was read.
- Settings are remembered, so next week only the reading changes. Preview is optional and can swap a question out.
- Questions, wrong choices and rules for repeated headings are the ones daily review uses. Headings here always have
  choices and are never typed.

## 4. Joining

- Players open **texasbiblebowl.org/play** or scan a code on the big screen, then enter the 5-digit game code.
- **No account is needed.** A guest gives a first name only, and the page asks for no last name. A device already signed
  in for practice fills in the name of whoever is practicing.
- **One device is one entry: a single player or a team.** A team types its members' first names and a team name, talks it
  over, and gives one answer for one score. Kids sharing a device play as a team.
- An adult's signed-in device can pick several of that account's people for one team. A child's device knows only that
  child, so teammates typed beside them are guests.
- Two players with the same name are asked to add an initial.†
- **The host can rename or remove anyone,** before or during a game, and can lock the game so nobody else joins.†
- People can join late. They start with only their head start.†
- Built for 30 devices, tested with 50, and full at 50.†

## 5. A question, step by step

1. **The question alone** shows for a few seconds, longer for long ones, so slower readers aren't behind.† A small
   line on every screen counts down to the choices.
2. **The choices appear and the clock starts:** 20 seconds unless the host picks 10, 30 or 60.† Each choice has a
   letter, a shape and a color, so nobody has to tell colors apart. The first tap is final.
3. **It ends** when everyone connected has answered or time runs out.
4. **The answer:**

```
 Which chapter is "The Ascension" in?          7 of 20

   A  Chapter 1   ██████████████  14   ✓
   B  Chapter 2   ████             4
   C  Chapter 3   ██               2
   D  Chapter 4                    0

 Acts 1:6–11                  [Show the verses]

 1 Sam 5,200   2 Ruth 4,900   3 Eli 4,750
 4 The Bereans 4,100   5 Joel 3,900             [Next]
```

- **Wrong answers appear as counts only.** Nobody's miss is named on the big screen.
- **The right choice keeps its color and gets a big green check, and the others fade,** on the phones and the big screen.
  The choices keep their places. On a phone, a wrong pick gets a big red cross. Mark's kids asked for this after missing
  the right answer when it was only written out.
- **Each phone privately shows** whether its player was right, the right answer, their score and place, and how far
  behind the next player they are.
- **The host taps Next by default,** so there is always time to discuss. Auto can be switched on or off during the game:
  it moves on after about 5 seconds when most were right and about 12 when most missed. The host can always pause. The big screen and
  every phone count down to the next question.
- **Phones show the full question and choices,** including the verse when the question is built from one. That is one
  verse at a time, so guests see it too. "Show the verses" opens a whole passage, so it stays on the big screen.

## 6. Scoring

- **Right: 1,000 points. Speed: up to 200 more,** falling steadily to 0 as the clock runs out. Two fast right answers
  never beat three slow ones. The host can turn speed off.
- The clock is measured on each phone from when it showed the choices, so a slow connection costs nothing. The server
  refuses times that couldn't be true.†
- **The big screen shows the top 5 after each question.**
- **Standings are hidden for the last three questions,** on the phones too, so the podium is a surprise. In games under
  10 questions, only the last one is hidden.†
- Equal scores share a place.†

### Head starts

- Points added at the start, shown beside the name in the lobby with no skill label. The host can turn them off for
  everyone.
- **They cover about half the gap,†** so knowing more still wins. Each person has an expected share right. The head start is
  half the distance from there to 90%, as a share of the game's points, never more than a fifth of them:

| Expected right | Head start in a 20-question game |
|---|---|
| 50% or less | +4,000 |
| 70% | +2,000 |
| 80% | +1,000 |
| 90% or more | none |

- **Someone new starts from their division:†** Elementary 55%, Junior 70%, Senior 80%, Adult 85%. A child too young for a
  division starts at 50%.
- **It carries over from one season to the next,** and keeps moving with each game.
- **It moves slowly:†** at most 5 percentage points a game, and only for games of 10 or more questions played alone.
  Only live games change it, since daily review deliberately asks what someone finds hard.
- **Guests start at none.** The host can tap a name in the lobby to give a small, medium or large one: +1,000, +2,000 or
  +4,000 in a 20-question game.
- **A team gets the average of its members',** and the host can change a team's the same way.
- These numbers are a starting point. After a few real games, check whether the same people always win.

## 7. Music and the podium

- Music plays **only from the big screen:** a lobby tune, a thinking tune that builds as time runs out, a drumroll and a
  podium fanfare. The host can mute it. Phones make no sound.†
- **It never stops during a game:** the thinking tune goes on through the reading, the clock and the answer, quickening
  only as time runs out, and the lobby tune follows the fanfare. The podium takes two
  seconds a place, with the drums building for each.
- Tracks must be free to use here without a fee, with the licence and source recorded beside the files. **Mark and his
  kids pick them** from a few choices.
- **Third place is revealed first, then second, then first.** Two awards ignore head starts and can go to anyone: most
  right, and longest run of right answers.
- Each phone shows its own final place and how many it got right. Nobody's last place is shown on the big screen.†
- Then **Replay the missed ones** asks again, with the same players and new scores, whatever at least a third missed, or the
  five most missed if that comes to fewer.† Silence counts as a miss, but not after someone's last answer, since they may
  have left.† **New game** keeps the players and returns to the settings.
- People who ask their device for less motion get none.†

## 8. What the game remembers

- **A signed-in player's misses go into their own daily review,** as if missed there. A chapter they haven't opened yet
  waits until they reach it.
- Right answers follow the review's rule: one that is due moves up a level, and an early one changes nothing.†
- **A team's miss counts for every signed-in member,** since none of them came up with it. A team's right answer
  counts for nobody, because we can't tell who knew it.
- Not answering counts for nothing in the review, since it may only mean a dropped phone.†
- Playing alone while signed in adds to the question totals. Guests and teams don't.†
- Anyone who can't open Practice, because its own launch setting is off for them, plays like a guest.†
- A game doesn't count toward the streak.† The streak is for the daily review.
- **Nothing is kept about guests.** Names, answers and scores are erased when the host closes the game, or two hours after
  the last activity.† Kept: each signed-in player's expected share right, which stays when a season's practice is erased,
  the host's settings, and which questions the host's last two games asked, with no names. No game history is kept.
- Deleting an account or a person erases theirs. The privacy page changes in the same release, including what a guest
  gives and how soon it goes.

## 9. When something goes wrong

- **A phone drops out:** it reconnects by itself with its name, score and place, even after its page is closed and opened.
- **The big screen drops out:** the game waits, the podium included. The host reopens it from the Host page, on any computer.
- **A server machine stops, or the site is updated, mid-game:** every answer is saved as it arrives. If another machine
  is running, devices move to it in a second or two and the game goes on. If none is, they reconnect once one is back,
  usually in under a minute, and the question in progress waits for the host to tap **Ask it again**. A connection that
  dies without closing takes six seconds to notice.
- **The server is asleep:** opening the Host or Play page wakes it, which takes about 40 seconds, and the page says so if
  someone is left waiting.
- **Someone guesses codes:** a code works only while its game is open, and too many wrong codes are slowed down. Only wrong
  ones count, because a whole class shares one internet address.
- **A player can't cheat with the browser's tools:** the right answer isn't sent to phones until the question ends, and
  only the server scores.

## 10. Limits that must hold

- **ESV licence:** a player's device gets at most one verse per question. A passage goes only to the signed-in host's
  screen, at most 20 verses at a time.
- **Any season's book,** and sets with several books.
- **Children's names** never go to another company, and appear only inside the game.
- **Launch setting:** a separate one for live games, Off, By link or On, as Practice has. It says who can host.
  Anyone with an open game's code can join it, so an admin can try one with guests while it is Off.
- **Any number of server machines.** Production has two, and the hosting company stops a spare one whenever it likes,
  even with a game's devices connected to it. So no machine owns a game: the game lives in the database, any machine can
  serve any device, and a change made through one reaches devices on another within about half a second.
- **Fly:** open connections don't keep a machine running when another can take them. Fly closes them (code 1012), and the
  devices reconnect to the other one ([Fly's docs](https://fly.io/docs/networking/websockets/)). The soft limit is 200
  connections a machine, because the default of 20 is less than a class.

Measured with 50 connections split between two servers, each held to one processor and 1 GB on a development computer,
with the database beside them: an answer was accepted within 65 ms, and the last screen changed 0.6 s after the last tap.
Fly's shared processors and a database across the network will be slower. That was timed by hand. `FullClassTest`
plays a whole game with 50 players, dropped phones and stopped servers, all in one process, and checks scores, not speed.

## 11. Left to the builder

The kind of live connection, what is stored and how, page layout within these sketches, exact colors, how reading time grows
with length, and how the work is divided.

**Before calling it done:** play whole games with 50 simulated devices, including dropped phones and a restart in the
middle; check by keyboard, on a phone-sized screen and across a room; then one real game on staging with Mark's group.
