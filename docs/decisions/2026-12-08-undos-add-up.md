# Undos add up (learning engine, stage 1)

Date: 2026-12-08

## Problem

An automatic correction that is wrong in one place kept coming back. Taking it back taught the keyboard
very little unless the ↶ chip was tapped:

- Backspace (the usual way out of a correction) only counted the undo. The second one asked "Stop changing
  X to Y?" once; if that chip was missed, nothing ever followed, however often the correction was undone.
- Only a tap on the ↶ chip blocked the correction after the same word in front.
- A correction learned from two hand fixes (`tk` → to) was never taken back by undoing it.

## Decision

A correction that is taken back **and the typed word then kept** is a kept undo
(`PersonalRules.confirmUndo`). The ↶ chip is one at once. A Backspace undo becomes one when the user goes
on with the restored word still standing right in front of the cursor (read from the editor): a letter,
Space, a mark, a glide, a pick from the strip, or Send / leaving the field. A second Backspace means the
word is being deleted and nothing more is learned; so does a tap elsewhere or an edit inside the word. A
glided word has nothing behind it yet, so there a letter, apostrophe, hyphen or strip pick changes the
word and does not count as keeping it.

Kept undos add up:

1. **One**: that correction is not made again after the same word in front (a spot block, as the chip
   already did; now Backspace earns it too).
2. **Two, for a correction the keyboard learned from hand fixes**: it is forgotten, with its counts. Two
   hand fixes taught it, two undos take it back. It can be learned again and then starts clean.
3. **Three**: it is not made anywhere any more. Saved as a learned Never change, said on the strip when
   it comes from the chip ("Won't fix again", tap to undo), and listed on What TypeBetter learned with a ✕.

Steps 2 and 3 only happen when the correction was taken back more often than it was left standing since
the first kept undo, and each kept undo must come within 60 days of the one before or the count starts
over. Every undo, kept or not, takes the "left standing" count back by one.

A correction the user wrote or imported (My corrections) is never switched off this way: only the spot
blocks apply, and the existing "Stop changing?" question stays their call. A starter-pack correction
can be stopped like a built-in one. Setting Never change by hand clears the pair's counts.

Why the "left standing" count: `ans` → and may be right forty times and wrong three. Counting only undos
would switch a good fix off. Corrections are counted only for pairs that have a kept undo already, so an
ordinary correction writes nothing.

## Typing, swipe, dictation

- Typing: all of the above.
- Swipe: a My correction applied to a glided word goes through the same undo, so the same rules apply.
  A glide shortened by Backspace (`needed` → need) is not a correction and teaches nothing, as before.
- Dictation: fixes made to a dictation get their ↶ chip in the undo chip's stage 2 (PR #48); its tap
  runs through `StripOffers.afterChipUndo`, so kept undos add up there with no further change. The counts
  are per pair, shared with typing: a fix undone three times is stopped for dictation and typing alike,
  as spot blocks already are. Backspace after a dictation deletes text and is not an undo.

## Not done here

- A correction deleted letter by letter after the cursor moved away is still not counted.
- Counts are per typed → corrected pair, not per rule (the undo chip's stage 3 adds rule ids).

## Review

Blind review (Fable, code-review high) on 9312249: 5 medium, 5 low, 2 nits. Fixed: undos that were not
kept now also take the "left standing" count back; a forgotten learned correction drops its counts and a
relearned one starts clean; a Backspace undo is confirmed only while the word still stands (editor read),
also on Send and on a strip pick; a learned stop no longer makes a new phone look in use to import; no
rewrite of the rules file at the cap or for a stale pair; only the user's own and imported corrections are
exempt; a learned correction that mostly stands is not forgotten; Never change by hand clears counts;
wording. Left as is: a double tap on ↶ could land on "Won't fix again" (needs a device to see; the tap
only takes the stop back, the spot blocks stay).
