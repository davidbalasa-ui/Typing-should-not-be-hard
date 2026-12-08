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
(`PersonalRules.confirmUndo`). The ↶ chip is one at once. A Backspace undo becomes one when the next key
writes something (a letter, Space, a mark, Enter, or a glide); a second Backspace means the word is being
deleted and nothing more is learned. A glided word has nothing behind it yet, so there a letter changes
the word and does not count as keeping it.

Kept undos add up:

1. **One**: that correction is not made again after the same word in front (a spot block, as the chip
   already did; now Backspace earns it too).
2. **Two, for a correction the keyboard learned from hand fixes**: it is forgotten. Two hand fixes taught
   it, two undos take it back. It can be learned again.
3. **Three within 60 days, and more undos than times it was left standing since the first**: it is not
   made anywhere any more. Saved as a learned Never change, said on the strip when it comes from the chip
   ("Won't fix again", tap to undo), and listed on What TypeBetter learned with a ✕.

A correction the user wrote themselves (My corrections) is never switched off this way: only the spot
blocks apply, and the existing "Stop changing?" question stays their call.

Why the "left standing" count: `ans` → and may be right forty times and wrong three. Counting only undos
would switch a good fix off. Corrections are counted only for pairs that have a kept undo already, so an
ordinary correction writes nothing.

## Typing, swipe, dictation

- Typing: all of the above.
- Swipe: a My correction applied to a glided word goes through the same undo, so the same rules apply.
  A glide shortened by Backspace (`needed` → need) is not a correction and teaches nothing, as before.
- Dictation: fixes made to a dictation get their ↶ chip in the undo chip's stage 2 (PR #48); its tap
  runs through `StripOffers.afterChipUndo`, so kept undos add up there with no further change. Backspace
  after a dictation deletes text and is not an undo, so it teaches nothing.

## Not done here

- A correction deleted letter by letter after the cursor moved away is still not counted.
- Counts are per typed → corrected pair, not per rule (the undo chip's stage 3 adds rule ids).
