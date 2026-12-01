# Two words typed without a space are split

David, 2026-11-30, with a screenshot of "Let me know when a decision ismade": "When words are stuck together
because its missing a space it doesn't get fixed." Then: "I don't want individual fixes, want real concrete
fixes." So this is one general rule for any two words, not a list of pairs.

## Cause

Every reader the keyboard had looked for one word near the typed one. `ismade` is two letters from `made`,
`image`, `shade`, `spade` and `slade`, so those were offered (the red-underline menu in the screenshot is
TypeBetter's own spell checker, `FlorisSpellCheckerService` → `LatinLanguageProvider.spell`) and nothing was
swapped. Nothing anywhere tried cutting the word in two.

## Decision (`MissingSpaceGate`)

For an English word the keyboard does not know (not in any keyboard language, not on My words, not learned),
try every cut into two dictionary words (one-letter halves only `a` and `I`) and look the pair up in the
shipped word-pair table `en_bigrams.txt` (150,000 pairs). The most common pair wins.

- **Offered** right behind the typed word (or behind the bold fix, when there is one) whenever the table
  has the pair, and first in the red-underline menu. A weak split beside an everyday word one edit away
  (`ofice`: office, "of ice") goes behind that fix, in the strip and in the menu. A cut the table has never
  seen (`silver quill`, `twin haven`, `ni ah`) is not offered: those are names and compound words meant as
  one. A word that starts an everyday word (`thei` → their, `toget`, `therefor`) is not split or offered at
  all: it is most likely that word, half typed.
- **Swapped in on Space** (Balanced) when the word has 4+ letters, one half is an everyday word (frequency
  252+: `is`, `the`, `to`, `you`), the pair is 4x more common than the next cut, the word does not start an
  everyday word (`therefor` → therefore), an everyday word one edit away needs a pair seen 500+ times
  (`tothe` vs `tithe`), and a one-letter half needs 300+, or 1,500+ when an everyday word is one edit away
  ("a lot" beats `slot`, `ineed` stays). Rare words one edit away or started by the typed word (`lemme`,
  `wearer`, below frequency 170) do not compete. When the taps read an everyday word (230+) cleanly
  (`withour` → without, `tosay` → today), that reading stands and the split is only offered. Aggressive:
  250 / 300 / 200 / 1,000. Cautious: offered only.
- **Contested**: when the pair is common (300+ at Balanced) but not swapped, no one-word fix is swapped
  either (`ineed` is "I need" or `indeed`): both are offered, the split first.
- A capitalised word after another word (most likely a name) and a word in capitals are only offered.
  Such a demoted strong split still stops a one-word fix from being swapped (`CANYOU` is not `Canyon`).
  The split keeps the typed case (`Ismade` → "Is made") and writes English `i` as `I`; en.json has no
  capitalised words, so `newyork` gives "new york".
- A fix of the user's own (My words one edit away) always wins: the split is then only offered.
- A run-together left as typed is not learned as a new word when its split is a real fix (swapped or
  holding the one-word fixes back): learned, it would become known and never be split again. A capitalised
  one is kept from learning only when its pair is written 500+ times (`Thankyou`, `Alot`); a rarer one may
  be a name and is learned (`Sowell`), and one the user took back from a split by Backspace is
  learned, like any undone correction. Run-togethers learned before this change stay learned. Long-pressing a split does not add it to My words.
- Backspace right after takes it back, like any correction; two undos offer "Don't fix" (Never change).
- A picked split pairs its first word with the word before it for learning, and its last with the next.

## en.json held run-togethers as words

The subtitle corpus behind `en.json` gave run-togethers a frequency, so the keyboard took them for words and
never fixed them. 30 were removed (as the 22 misspellings were on 2026-11-24): ofthe, inthe, anda, ofa,
fora, itis, ona, alot, aswell, andi, ata, atleast, iam, howto, ofcourse, eachother, iknow, upa, seta, noone,
infront, infact, thankyou, tous, asif, ifa, doa, incase, beto, everytime. Chosen by listing every en.json
word whose best cut is a pair seen 200+ times with an everyday half, keeping by hand the real words (maybe,
area, onto, anew, todo, togo, goto, tome, ahold, atone, therein, ...), and keeping the short ones that start
an everyday word (ina, isa, asa, bein, nota, forme, upto, ...): the split is not offered for those (they may
be half typed), so removed they would only have been "fixed" to an unrelated word (`bein` → vein). The test
populations treat the 30 as English, not as foreign stand-ins (`EvalKeyboard.RUN_TOGETHERS`).

## Measured (`MissingSpaceEvalTest`, Balanced)

- 143,895 run-together pairs from the table: the right split offered for 98.4 %, swapped on Space for
  70.8 % (81.1 % of real uses, weighted by how often the pair is written).
- 55,696 one-letter typos of the 20,000 most common words: split instead of fixed 0.02 % (`byan` →
  "by an", not Bryan), one-word fix held back 0.03 %, split shown ahead of the fix 0.05 %.
- 47,681 German words as stand-ins for names and jargon: 0.06 % split.
- David's starter pack (108 names and game words not in en.json): 0 split, none offered.
- Outside the committed test, 41,173 real English words that en.json lacks (wordfreq list): 152 split
  (0.37 %), most of them run-togethers people do mean as two words (`forthe`, `ifyou`, `eventhough`,
  `goodmorning`); about 40 genuine rare words (`albumin`, `befit`, `flagon`, `winsome`). Backspace and
  "Don't fix" cover those.
