#!/bin/sh
# Guard for the attach grace period in the supervisor.
#
# A head unit decides whether to offer CarPlay inside a window that opens when
# it powers up: on a cold start the measured gap from SET_CONFIGURATION to
# 0x40/0x51 is 22-27 s, with no traffic in between.  Re-presenting the gadget
# inside that window wedges the head unit's CarPlay stack -- it keeps
# enumerating us but never sends 0x51 again, and only a head-unit bus reset
# clears it (orangecar, docs/protocol.md 7.3: ten re-presentations, two board
# reboots, no recovery).
#
# Our own retry ladder used to re-present after 1 s, 3 s, 7 s and 15 s, i.e.
# squarely inside that window, and the symptom matches: after one failure the
# car stops listing the box until it is power cycled.  So these guards pin:
#
#   1. a grace period exists and is at least the measured window;
#   2. it is measured from the last *configured* event, not from boot -- a
#      cable that was just plugged in must enumerate at once;
#   3. the wait happens before the gadget is presented again, and only on the
#      attach path (host mode must never be delayed);
#   4. it can be disabled from the environment for bench work.
#
# Run with sh from the project root.
set -eu
source_file=${1:-deploy/opi4/scripts/carplay_supervisor.sh}
[ -f "$source_file" ] || { echo "FAIL: missing $source_file" >&2; exit 1; }

fail() { echo "FAIL: $*" >&2; exit 1; }
pass() { echo "ok - $*"; }

line_of() { grep -n "$1" "$source_file" | head -1 | cut -d: -f1; }

# ---- 1. the knob exists and is long enough -------------------------------
grace=$(line_of '^ATTACH_GRACE_MS=')
[ -n "$grace" ] || fail "ATTACH_GRACE_MS is gone; the retry ladder is back inside the head unit's boot window"
grep -q 'CARPLAY_ATTACH_GRACE_MS' "$source_file" ||
	fail "the grace is not overridable; every bench run would pay 45 s"
ms=$(sed -n "${grace}p" "$source_file" | sed 's/.*:-\([0-9]*\).*/\1/')
case "$ms" in ''|*[!0-9]*) fail "cannot read the default grace from: $(sed -n "${grace}p" "$source_file")" ;; esac
[ "$ms" -ge 45000 ] ||
	fail "the default grace is ${ms}ms; the measured cold-boot window alone is 22-27 s"
pass "attach grace defaults to ${ms}ms and stays overridable"

# ---- 2. measured from the last configured event --------------------------
stamp=$(line_of '^LAST_CONFIGURED_STAMP=')
[ -n "$stamp" ] || fail "there is no record of when the head unit last configured us"
grep -q '^            record_configured_uptime$' "$source_file" ||
	fail "nothing ever writes LAST_CONFIGURED_STAMP; the grace would never arm"
writer=$(line_of '^            record_configured_uptime$')
conf=$(grep -n 'if \[ "\$current" = configured \]' "$source_file" | head -1 | cut -d: -f1)
[ -n "$conf" ] || fail "the UDC observer no longer watches for 'configured'"
[ "$writer" -gt "$conf" ] ||
	fail "the stamp is written outside the configured branch (line $writer vs $conf)"
pass "the window opens on 'configured', not on boot"

# ---- 3. the wait runs before the gadget is presented --------------------
fn=$(line_of '^attach_grace_wait()')
[ -n "$fn" ] || fail "attach_grace_wait() is gone"
call=$(grep -n '^        attach_grace_wait$' "$source_file" | head -1 | cut -d: -f1)
[ -n "$call" ] || fail "attach_grace_wait() is never called; the function alone does nothing"
attach=$(line_of 'elif ! attach_gadget; then')
[ -n "$attach" ] || fail "attach_gadget() is no longer called from the loop"
[ "$call" -lt "$attach" ] ||
	fail "the grace runs after the attach (line $call vs $attach)"
# Only on the attach path: host mode owns the bus and must not be delayed.
prev=$(sed -n "$((call - 1))p" "$source_file")
printf '%s' "$prev" | grep -q 'if should_attach; then' ||
	fail "attach_grace_wait() is not gated on should_attach; host mode would sleep through the role switch"
pass "the grace sits on the attach path, before the presentation"

# ---- 4. the sleep uses the remaining time, not a fixed delay ------------
grep -q '_remaining=\$((_grace - _elapsed))' "$source_file" ||
	fail "the wait does not use the remaining time; a late retry would still sleep the full grace"
grep -q 'sleep "\$_remaining"' "$source_file" ||
	fail "the wait does not sleep the remaining time"
pass "only the remaining part of the window is waited out"

# Exercise the actual reader with a controlled boot identity and monotonic
# clock. No USB access or real sleeping is allowed in these regressions.
tmp=$(mktemp -d "${TMPDIR:-/tmp}/carplay-attach-grace.XXXXXX")
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
for fn in attach_grace_wait record_configured_uptime; do
    sed -n "/^$fn() {/,/^}/p" "$source_file" >> "$tmp/functions.sh"
done
. "$tmp/functions.sh"
LAST_CONFIGURED_STAMP=$tmp/last-configured.uptime
ATTACH_GRACE_MS=45000
TEST_BOOT=aaaaaaaa-1111-2222-3333-444444444444
TEST_NOW=39
cat() {
    if [ "$*" = /proc/sys/kernel/random/boot_id ]; then
        [ -n "$TEST_BOOT" ] || return 1
        printf '%s\n' "$TEST_BOOT"
    else
        command cat "$@"
    fi
}
cut() {
    if [ "$*" = '-d. -f1 /proc/uptime' ]; then
        printf '%s\n' "$TEST_NOW"
    else
        command cut "$@"
    fi
}
sleep() { printf '%s\n' "$*" >> "$tmp/sleeps"; }
log_event() { printf '%s\n' "$*" >> "$tmp/events"; }
expect_wait() {
    : > "$tmp/sleeps"
    attach_grace_wait
    actual=$(cat "$tmp/sleeps")
    [ "$actual" = "$1" ] || fail "$2: expected wait '${1:-none}', got '${actual:-none}'"
    pass "$2"
}

# Reproduce the field failure: a numeric stamp from an earlier boot at 27 s
# must not make a new boot at 39 s sleep another 33 s.
printf '27\n' > "$LAST_CONFIGURED_STAMP"
expect_wait '' 'legacy timestamp cannot delay a new boot'
printf '%s 27\n' bbbbbbbb-1111-2222-3333-444444444444 > "$LAST_CONFIGURED_STAMP"
expect_wait '' 'another boot cannot delay attachment'

printf '%s 27\n' "$TEST_BOOT" > "$LAST_CONFIGURED_STAMP"
expect_wait 33 'same boot waits only the remaining protection window'
TEST_NOW=71
expect_wait 1 'same boot retains the last second of protection'
TEST_NOW=72
expect_wait '' 'expired protection does not wait'
TEST_NOW=26
expect_wait '' 'future timestamp does not wait'
TEST_NOW=39
ATTACH_GRACE_MS=0
expect_wait '' 'bench override disables protection'
ATTACH_GRACE_MS=45000
TEST_BOOT=
expect_wait '' 'unavailable boot identity does not reuse a timestamp'
TEST_BOOT=aaaaaaaa-1111-2222-3333-444444444444

for invalid in '' "$TEST_BOOT" "$TEST_BOOT nope" "$TEST_BOOT -1" \
    "$TEST_BOOT 027" "$TEST_BOOT 999999999999999999999999" "$TEST_BOOT 27 extra"; do
    printf '%s\n' "$invalid" > "$LAST_CONFIGURED_STAMP"
    expect_wait '' 'malformed record does not arm protection'
done
rm -f "$LAST_CONFIGURED_STAMP"
expect_wait '' 'missing record does not delay first attachment'

TEST_NOW=100
record_configured_uptime
[ "$(cat "$LAST_CONFIGURED_STAMP")" = "$TEST_BOOT 100" ] ||
    fail 'configured event did not persist boot identity with uptime'
TEST_NOW=110
# Reload functions to model a supervisor restart without a system reboot.
( . "$tmp/functions.sh"; expect_wait 35 'service restart preserves protection in the same boot' )
TEST_BOOT=bbbbbbbb-1111-2222-3333-444444444444
TEST_NOW=105
expect_wait '' 'system restart ignores a valid record from the previous boot'
record_configured_uptime
TEST_NOW=115
expect_wait 35 'a configured event in the new boot arms its own protection'
pass "all attach-grace guards hold"
