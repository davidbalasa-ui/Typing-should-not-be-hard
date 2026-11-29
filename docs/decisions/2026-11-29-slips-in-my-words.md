# A slip in one of my own words is fixed on Space

David, 2026-11-29, adding the My correction `xyloz` → `Xylos` by hand (his 47th): "I feel like I shouldn't
have had to add this."

## Cause

Xylos is on My words (starter pack, `StarterPack.kt`). The keyboard already offered the user's own words one
edit away (`personalCorrectionsFor` in `LatinLanguageProvider`), but Space could only take one through the
dictionary's gate (`allowAutoCommit`). Without taps that gate needs a dictionary word one edit away
(`!distance1Empty`), and with taps the tap reader only reads dictionary words. A made-up name has neither:
en.json has no word one edit from `xyloz` (no word starting `xyl` at all), so the gate stayed shut and Xylos
was only offered.

## Decision (`OwnWordSlipGate`)

Space takes the own word, when the ordinary gate did not open, if all of this holds:
- it is on My words (not only learned from typing) and is the only own or learned word one edit away;
- no dictionary word is one edit away (otherwise the ordinary rules decide, unchanged);
- the typed word starts no other word, dictionary or own (it may be half typed);
- both words have 4+ letters (was 5+ at Balanced until the follow-up below);
- the slip is one a finger makes: a letter too many or too few, two letters swapped, or a neighbouring key
  (within `ContextualFixes.NEIGHBOUR_SQ_DIST`). A far key (`Shelton` for Sheldon) is only offered.
  Aggressive accepts any changed letter.
- Never at Cautious. The typed word is already unknown in every keyboard language before this is asked.

A capitalised word after another word is allowed here (unlike dictionary fixes): the target itself is a
name the user chose. The typed word stays tappable, left-most, so the swap can be refused from the strip,
and Backspace undoes it as with any correction.

## Measured (`OwnWordSlipEvalTest`)

Starter pack as My words; 12,057 finger slips of its 5+ letter words (first version) that are not English words; 47,724
German words absent from en.json as the stand-in for names typed on purpose.

```
strength     slips fixed   wrong word   foreign word swapped
Cautious          0 %          0 %          0
Balanced       75.8 %          0 %          0
Aggressive     75.8 %          0 %          2 (agentin → agentId, loreley → Lorelei)
```

The 24 % not fixed are slips that start another word, sit one edit from an English word, or are one edit
from two of the user's words; those stay offered on the strip as before.

## Left as it was

When Space comes before the strip has caught up with the last letter, only My corrections apply
(`NlpManager.getAutoCommitCandidate`); this rule needs the dictionary and runs with the strip.

## Follow-up: four letters at Balanced too (2026-11-29)

David: "Why not 4 letter words too?" Balanced now needs 4+ letters, like Aggressive; 3-letter words
(`Kas`) still only get offered. Measured the same way, starter pack 4+ letters (14 more words: Niah, Rory,
Fido, Lyla, …): 12,796 slips.

```
strength     slips fixed   wrong word   foreign word swapped
Balanced       72.9 %          0 %          0
Aggressive     72.9 %          0 %          2 (unchanged)
```

The 739 slips of 4-letter words alone: 221 fixed (30 %), 0 wrong, 0 foreign swapped. Most 4-letter slips sit
one letter from an English word, so the ordinary rules keep deciding those, as before.

A My word with an `s` on the end (Niahs, ChatGPTs, Xyloss) is its plural, typed on purpose, so it is only
offered, never swapped. The first version stripped the s from 5+ letter words too (`chatgpts` → ChatGPT);
the review of PR #33 caught it for Niahs. The eval now checks every My word plus s stays as typed. Cost: 40
slips that are a doubled final s (`xyloss`) are offered instead of fixed (73.2 % → 72.9 %).
