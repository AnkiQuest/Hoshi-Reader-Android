# Temporary diagnosis script; see .github/workflows/android-ci.yml.
export GRADLE_OPTS="${GRADLE_OPTS:-} $RETRIES"
threads() { for p in $(pgrep java); do { tr '\0' ' ' < /proc/$p/cmdline | cut -c1-300; echo; jcmd $p GC.heap_info; jcmd $p Thread.print -l; } > "$OUT/threads-$1-$p.txt" 2>&1; done; }
sample() { while sleep 15; do { date -u +%T; free -m | sed -n 2p; for p in $(pgrep java); do echo "$p $(tr '\0' ' ' < /proc/$p/cmdline | grep -oE 'GradleDaemonMain|KotlinCompileDaemon|GradleWorkerMain|GradleWrapperMain' | head -1) $(awk '/VmRSS/{print $2}' /proc/$p/status) $(timeout 5 jstat -gcutil $p | tail -1)"; done; } >> "$OUT/samples.txt" 2>&1; done; }
sample & S=$!
rc=0
if [ -z "$LOOP" ]; then
  cat > "$RUNNER_TEMP/oom.sh" <<X
#!/bin/sh
{ date -u +%T; for p in \$(pgrep java); do echo "pid \$p"; jcmd \$p GC.heap_info; jcmd \$p Thread.print; done; } >> "$OUT/oom.txt" 2>&1
X
  chmod +x "$RUNNER_TEMP/oom.sh"
  J="-Dorg.gradle.jvmargs=-Xmx$HEAP -Dfile.encoding=UTF-8 -Xlog:gc:file=$OUT/gc-%p.log:uptime,utctime -XX:OnOutOfMemoryError=$RUNNER_TEMP/oom.sh"
  ( sleep 1200; threads a ) & W=$!
  timeout 1260 ./gradlew --stacktrace "$J" assembleDebug lintDebug testDebugUnitTest; rc=$?
  kill $W; cp -r "$GRADLE_USER_HOME"/daemon/*/daemon-*.out.log "$OUT"/ ; grep -hE "OutOfMemory" "$OUT"/*.log | sort | uniq -c
else
  J="-Dorg.gradle.jvmargs=-Xmx6g -Dfile.encoding=UTF-8"
  ./gradlew "$J" compileDebugUnitTestKotlin transformDebugUnitTestClassesWithAsm || exit 1
  for i in $(seq 1 16); do
    for _ in 1 2 3; do timeout 420 sh -c 'while :; do :; done' & done
    ( sleep 360; threads "$i-a"; sleep 30; threads "$i-b" ) & W=$!
    timeout 420 ./gradlew --stacktrace "$J" testDebugUnitTest --rerun; r=$?
    kill $W; pkill -f 'while :; do' ; echo "loop $i rc=$r $(date -u +%T)" | tee -a "$OUT/loops.txt"
    [ $r = 0 ] || { rc=$r; cp -r app/build/test-results "$OUT/results-$i"; [ $r = 124 ] && break; }
  done
fi
kill $S; exit $rc
