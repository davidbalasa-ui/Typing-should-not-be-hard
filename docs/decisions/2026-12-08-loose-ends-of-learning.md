# Loose ends of learning (learning stage 4)

2026-12-08. Three findings of the full audit that were handed to the learning thread, and one that stays open.

## A tapped word followed directly by a glide (A2-03): not in this stage

Tapping `teh` and then gliding `quick` with no Space between gives `teh quick`: the tapped word is never
corrected, counted or learned. A fix was written (the glide ends the word the way Space does) and taken out
again after the blind review:

- by the time the glide is written, the strip already holds the glide's other readings, and the corrector
  refuses to work a word out while it does (`NlpManager.autoCommitComputedNow`, `stripIsDirect`), so the
  correction would not have been made;
- writing a correction and a glide in one step uses up the one-shot hold that keeps the glide's other readings
  in the strip (`holdNextSuggest`), and leaves the cached text one edit behind for the glide's own bookkeeping.

Learning the word without deciding on its correction would teach the keyboard slips, so nothing is done
half-way. It needs a change to how the strip is held across two edits, checked on a phone. Still open.

## Misheard names counted as words the user uses (A3-14)

Every plain dictation was counted into the usage ranking before it was committed. "Strad", written by the speech
model for the My word Strahd at the start of a sentence, became one of the user's common words after three
dictations, and from then on was never turned into Strahd anywhere.

- Counting moved behind the commit (`DictateController`): a dictation that did not reach a field is not counted.
  Whether the field allows counting (not incognito, learning on, same language) is still asked before the
  commit, while that field is the active one.
- Words that may be one of the user's names misheard are left out (`HeardNameFixer.withoutSoundAlikes`): same
  sound as exactly one My word, and either unknown to the dictionary or a rare word written with a capital.
  Common words and lower-case words are counted as before.
- Not covered: a dictation the user deletes straight away is still counted.

## Deleting a learned word from My words (A4-05) and from Learned words (A4-20)

A word the keyboard promoted by itself after three sightings stayed marked as learned after it was deleted from
My words: still suggested, still never corrected, and unable to be learned afresh.

- Deleting or renaming a word in My words (`PersonalWords.removeWords(forgetLearned = true)`) now also forgets
  it in the learned-words store, in every language (`LearnedWordsStore.forgetWordsNamed`). The word starts from
  zero: typed three more times it is learned again.
- A restore, an import and the starter pack's switch do not forget learned rows: they move whole lists and can
  be undone, a forgotten row cannot.
- A rename that only changes capitals keeps what was learned.
- "Forget" on the Learned words screen removes the My words entry by the word itself, not by the phone's
  language, so it also works when the phone and the keyboard are set to different kinds of English. My words
  holds one entry per word, so the same spelling learned in a second language is forgotten with it.

## Tests

`HeardNameFixerTest` covers the counting rule. The other changes are in the Android app module, which has
no unit test harness for the keyboard service or the Room stores; they are covered by review and the CI build.

## Blind review (2026-12-09)

Ten findings. Six were about the A2-03 change, which was taken out (above). The rest: a blocked pair
("Never change") is counted again; the counting runs off the main thread and cannot cut the dictation's
bookkeeping short; Forget on one learned row also forgets the same spelling in other languages.

Second round, seven findings, fixed: the count no longer suspends the dictation after the commit; whether the
field allows counting is asked before the commit; a streamed dictation whose preview could not be replaced is
counted as before; bulk removals keep learned rows; a learned row retitled to another spelling is found by its
key; nothing is forgotten when My words cannot be changed; "Forget all" is one removal. Answered, not changed:
a word kept with the ↶ chip in one spot only is still left out of the count (a block in one spot does not say
the word is the user's everywhere); the weekly word total leaves out the few words taken out of the count.
Not in this diff: the old "User dictionary" screen deletes straight from the database and still leaves the
learned row.
