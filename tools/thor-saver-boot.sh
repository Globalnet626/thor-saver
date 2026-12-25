#!/system/bin/sh

# Restart the persistent AYN process once if it started before Vector was ready.
case "$(getprop ro.build.display.id)" in
    Thor_V1.0.0.377_20260206_165408_user) name="Thor Saver" ;;
    Odin3_V1.0.0.187_20260616_193307_user) name="Odin Saver" ;;
    *) exit 0 ;;
esac

vector=/data/adb/lspd/cli
elapsed=0
while [ "$(getprop sys.boot_completed)" != 1 ] || [ ! -x "$vector" ]; do
    [ "$elapsed" -lt 90 ] || exit 0
    sleep 1
    elapsed=$((elapsed + 1))
done

"$vector" modules ls -e | grep -q '^app\.thorsaver[[:space:]]' || exit 0
"$vector" scope ls app.thorsaver | grep -Eq '^com\.odin\.settings[[:space:]]+0[[:space:]]*$' || exit 0

hooks_ready() {
    logcat -d --pid="$1" -s VectorLegacyBridge | grep -Fq "$name: hooks ready for "
}

old_pid=$(pidof com.odin.settings)
case "$old_pid" in
    ''|*[!0-9]*) exit 0 ;;
esac
hooks_ready "$old_pid" && exit 0

# AYN marks the app persistent, so Android starts it again after termination.
kill -TERM "$old_pid" || exit 1
for attempt in 1 2 3 4 5 6 7 8 9 10; do
    sleep 1
    new_pid=$(pidof com.odin.settings)
    case "$new_pid" in
        ''|*[!0-9]*) continue ;;
    esac
    if [ "$new_pid" != "$old_pid" ] && hooks_ready "$new_pid"; then
        log -t ThorSaverBoot 'Reloaded Odin Settings after Vector started'
        exit 0
    fi
done
log -p w -t ThorSaverBoot 'Odin Settings restarted without a Thor Saver readiness log'
