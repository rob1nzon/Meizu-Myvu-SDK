# Navigation icon owner validation

2026-11-30: owner reports HUD test labelled LEFT (ic=3) actually shows U-turn;
test labelled RIGHT (ic=2) actually shows left.

Confirmed on the owner's glasses: 2 = left; 3 = U-turn.
Right-turn icon remains unknown. Do not infer it by swapping 2 and 3.
Keep this finding separate from the remote AI launch upstream PR.
