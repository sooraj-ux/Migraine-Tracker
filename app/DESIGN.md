# How the app looks, and why

**Who and when:** one person, once in the evening for a minute, or in the middle of a
migraine with light hurting and one hand free. Every choice below follows from that.

**The one picture: a horizon.** It is in the icon, on Today and under every week in
History (`ui/Horizon.kt`). A logged day is a solid piece of line, a day nobody logged is
dotted, and a headache is a low sun on the line. An outlined sun is medicine taken early
with no headache. A gap in the record therefore looks like a gap, never like a good day,
and the shapes still work without colour. Don't add a second decorative idea.

**Colour has a job** (`ui/Theme.kt`). Green is the record and its buttons. Amber is pain:
the attack button, the pain scale, the suns, the doctor notes. No pure white anywhere, and the
attack form is always dim. Text keeps at least 4.5 to 1 contrast.

**Letters:** Atkinson Hyperlegible Next, drawn for people with low vision. SIL Open Font
License; the licence text is in `src/main/assets/`.

**Controls** (`ui/Parts.kt`)
- Answers are at least 52 dp high and fill the width, in 1, 2, 3, 5 or 6 columns.
- Nothing is chosen in advance. A second tap clears an answer.
- "None" saves a real 0, so an empty answer and zero stay different.
- The result appears next to the tap: the chosen day opens right under the calendar.
- Every save is confirmed; leaving a changed form asks first.

**Words:** buttons name what they do ("Save attack"). Short sentences, no blame for
missed days, no guesses about causes.

**Check before merging:** the pictures the tests make, including the small phone with
1.5x text (`9_small_*`), and the dark ones (`7_*`).
