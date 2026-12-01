# The next word fixes the word before; apostrophe-plus-slip and vowel spelling slips

David, 2026-12-01: "I don't want individual fixes want real concrete fixes" and "can you just look at my chat
history and see some of the issues I've had with spelling?"

## What his messages showed

143 of his own messages in this project, 85 slips (dictation mishearings and capitals of product names
aside). Checked against main after PR #35 (word-pair model) and PR #34 (missing space, separate):

| Cause | His examples | Before this change |
|---|---|---|
| Slip onto a real word, short and rare | `jt`, `ot`, `tk`, `ise`, `cam`, `ans` | Fixed by PR #35 when a word comes before it; **never at the start of a sentence** |
| Missing apostrophe that only the next word settles | `Ill do`, `its been`, `its missing` | Left (the word before cannot tell `ill` from I'll) |
| Missing apostrophe *and* a finger slip | `shpuldnt` | Left: two edits away, nothing offered to swap |
| One vowel for another, spelled as it sounds | `sentance`, `seperate` | Offered, never swapped: the taps say `a` is far from `e` |
| Run-together words | `totype`, `adda`, `beforeit` | PR #34 |
| Slip that lands on an everyday word | `fox a letter`, `getting if the`, `bloat out token`, `your done` | Left, and still left (see Not done) |

## Decisions

### 1. The next word judges the word before (`NextWordCheck`)

When Space ends a word, the word before it (if Space left that one exactly as typed) is judged again with
both neighbours: `log P(x | before) + log P(next | x)`, from the same `RealWordModel` (word list plus bigram
table). Readings: one neighbouring key away (typed word under frequency 230, as at Space), or the apostrophe
put back (`its` → it's, `ill` → I'll; a `'s` form only when it is the commoner spelling).

- Swapped when the reading is e^8 likelier (neighbouring key; e^7 at Aggressive) or e^2 likelier (apostrophe,
  the margin Space already uses). Cautious: never. Never when the table has seen the typed word on both
  sides, never a My word, learned word, other-language word, or a capitalised word mid-sentence.
- Only `word next` followed by the space just typed, with nothing in between; the text is read from the
  editor itself. Backspace right after puts the word back as typed and counts as an undo of that correction
  (learned, and "Don't fix" on the second time), like every silent correction.
- Punctuation after the next word (`Ill do.`) does not trigger it; only Space does. Not when that Space
  already changed something (a fix of the new word, `i` → I), so one Backspace always takes back exactly
  what one Space did. Not when the cursor has moved since the word was typed, and a new line counts as
  a sentence start.
- "Don't fix" (Never change) on the swap stops it, as at Space.

### 2. Apostrophe plus one finger slip (`SpellingSlips.contractionSlip`)

An unknown word one finger slip (neighbouring key, letter left out or added, two letters swapped) from a
contraction's spelling without the apostrophe. The word list holds many of those spellings as words because
its corpus wrote them (`shouldnt` 164, `didnt` 209); where the contraction is 15+ points commoner they count
as the contraction, not as words of their own (`well`, `were`, `hell`, `shed`, `shell` stay words). Swapped
when it is the only such contraction and no other word is one edit away.

### 3. One vowel for another (`SpellingSlips.vowelSlip`)

An unknown word of 5+ letters with one vowel (not the last letter) that, changed to another vowel, gives
exactly one dictionary word of frequency 170+: swapped even though the taps were far from that key. Not when
the typed word starts other words, not when something else is already swapped in, offered only for a
capitalised word mid-sentence.

## Measured

`NextWordEvalTest`: the 100,000 three-word runs of `en_trigrams.txt`, each judged with its pairs taken out of
the bigram table entirely (a sentence the table never saw, the pessimistic case) or with only its own count
taken out.

```
                                    correctly typed changed   slips fixed   apostrophes put back
pairs removed, word before             0.03 %                  33.7 %          71.0 %
own count removed, word before         0.00 %                  76.6 %          75.8 %
pairs removed, sentence start          0.01 %                  33.9 %          71.0 %
  of slips Space could not fix at a sentence start: 33.8 % now fixed
Aggressive, pairs removed              0.03 %                  43.6 %
```

`SpellingSlipEvalTest` (shipped en.json; must-stay = 47,725 German words absent from en.json, the stand-ins
for names and jargon):

```
apostrophe + slip   2,711 slips of 37 contractions   65.4 % fixed   1 of 47,725 swapped (wohnt → won't)
vowel slip        228,623 slips                      95.1 % fixed   287 of 47,725 swapped (0.60 %)
```

The vowel rule's 0.60 % is the same ceiling the sound-alike rule was held to (under 1 %): `groll` → grill,
`flink` → flank. A name typed with a capital mid-sentence is never swapped, and My words never are.

## Not done

- `fox a letter` → fix, `getting if the` → of, `bloat out token` → our, `your done` → you're: on the shipped
  tables `fix a` is only 9× likelier than `fox a`, and between two everyday words a wrong swap costs more than
  it fixes (measured: no setting fixed any of them without changing correct words). That needs a larger word
  table or a grammar model, not another rule.
- Capitals for names the word list holds in lower case (`english`, `github`, `whisper`): en.json has no
  capitals at all. A word can be capitalised by adding it to My words with its capital.
