# K-2 Loopback Test — Shizuku-fork harness + protocol (1.67.0-PRO, vc 132)

**Status: D6 OPEN — no fork is installed, no test has run. This document is the
harness + protocol only.** The verdict fields below are blank until the user
answers D6 (trust/install a Shizuku fork — a different signer — for the
loopback test?). Default if unanswered: no test; the claims stay unverified.
That is a complete S2, not a failure.

Source: `work/1.67.0/BUILD_SPEC_1570.md` §6 (D6 framing). The builder installs
no fork and does not decide D6.

## Why this test exists

Official Shizuku 13.6.0 dies on reboot and needs a manual restart (Wi-Fi
pairing). Three forks claim a loopback start that survives a reboot without
Wi-Fi. If one of them works, the 1.67.0 watchdog (app-side Accessibility
re-apply) gets a live Shizuku transport after reboot too. If none works, the
app-side watchdog is still the answer — the fork question just closes.

## Forks under test (one fork per run — never two servers at once)

| Fork | Binary (APK) | Licence | Claim under test |
|---|---|---|---|
| Shizuku-Next 14.0.x-next | Release APK from `github.com/rushiranpise/Shizuku-Next` | Apache-2.0, ~3.5k stars | Start-on-boot + Watchdog restart the server after reboot; note its own caveat — "Start on boot: supported start methods only", i.e. Wi-Fi is still needed to re-pair/start on a non-root phone |
| kirizuku | Release APK from `github.com/kasimeka/kirizuku` | **UNVERIFIED — record the licence from the repo before installing** | "Loopback" start without Wi-Fi/USB debugging after one ADB pairing |
| ReShizukuX | Release APK from its repo — **verify the repo URL + licence at test time** (the research cites the claim, not a verified release) | **UNVERIFIED — record before installing** | "No-Wi-Fi revival" via loopback probe on port 5555 after one ADB pairing |
| Official Shizuku 13.6.0 (control) | `moe.shizuku.privileged.api` (already on the phone) | — | Dies on reboot; manual restart needed (known — the control run proves the harness can detect the difference) |

## Protocol (each fork run, in order — the user runs this; the harness is this doc + a checklist)

**0. Prerequisites (D6 yes + the approved Wi-Fi session).** The first pairing
still needs Wi-Fi once per fork (every claim says "after one ADB pairing" —
the pairing is the price of entry). Record the fork version + APK SHA-256 +
signer before installing. Do NOT uninstall official Shizuku first — stop its
server, then install the fork; only one server binds the port.

**1. Pair once.** Wi-Fi on, wireless debugging pairing (6-digit code), start
the fork server, authorise Jarvis, grant the watchdog grant via the fork
(same two commands as S1.2 — this also re-tests the grant path through the
fork transport).

**2. Baseline (Wi-Fi ON).** Confirm the guard re-applies Accessibility after
turning it off (two ticks) and the helper/watchdog state reads correctly.

**3. Reboot, Wi-Fi OFF.** Reboot the phone. Leave Wi-Fi OFF (and no hotspot
— hotspot is excluded by the mission constraints, and the thedjchi issue
#165 hotspot hack is "not planned" / not reliably reproducible). Do not
touch the Shizuku/fork app.

**4. Start attempt.** Open the fork app (only the app open — no pairing, no
Wi-Fi toggle) and attempt its start. Record: does the server start? What
does it say (loopback? waiting for Wi-Fi? error text — COPY it)?

**5. Verdict (per fork, all four must be recorded):**

- (a) server UP with Wi-Fi off after reboot — YES/NO
- (b) Jarvis guard re-apply works through the fork with Shizuku down — YES/NO
- (c) Accessibility self-heal without Wi-Fi — YES/NO
- (d) any banking/UPI or Play Integrity behaviour change observed — YES/NO + what

A fork passes only if (a)+(b)+(c) are all YES.

**6. Cleanup.** Stop the fork server, uninstall the fork if not adopted,
restart official Shizuku, re-verify the guard. Record the rollback result too.

## Verdict template (blank until the test runs)

| Fork | Version + APK SHA-256 + signer | (a) server UP, Wi-Fi off, after reboot | (b) guard re-apply via fork | (c) Accessibility self-heal, no Wi-Fi | (d) banking/UPI / Play Integrity change | Rollback verified |
|---|---|---|---|---|---|---|
| Shizuku-Next | _blank_ | _blank_ | _blank_ | _blank_ | _blank_ | _blank_ |
| kirizuku | _blank_ | _blank_ | _blank_ | _blank_ | _blank_ | _blank_ |
| ReShizukuX | _blank_ | _blank_ | _blank_ | _blank_ | _blank_ | _blank_ |
| Official 13.6.0 (control) | _blank_ | _blank_ | _blank_ | _blank_ | _blank_ | _blank_ |

**Overall verdict:** _blank — no fork adopted / fork adopted: ___ (only after a
passing verdict + its own phone checks)._

## Safety notes (read before installing anything)

- A fork is a **different signer = different trust**. Never grant a fork
  anything beyond the two watchdog commands (`pm grant … WRITE_SECURE_SETTINGS`
  + `cmd appops set … ACCESS_RESTRICTED_SETTINGS allow`).
- Hiding debugging/root state from banking apps is circumvention — do not
  build the agent around it.
- The loopback mechanism, if it works, is a **start** mechanism, not a
  privilege escalation — it still only grants what the shell can grant.
- Record the exact error text at step 4 (copy it) — a vague "didn't work"
  cannot be debugged later.

## What stays undecided (D6)

Whether to install any fork at all; which fork, if any, to adopt after a
passing verdict; whether a passing fork replaces official Shizuku or runs
alongside it. Adoption is a separate decision after the verdict, with its
own phone checks.
