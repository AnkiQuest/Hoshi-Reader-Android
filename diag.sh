# Temporary diagnosis script; see .github/workflows/android-ci.yml.
export GRADLE_OPTS="${GRADLE_OPTS:-} $RETRIES"
threads() { for p in $(pgrep java); do { tr '\0' ' ' < /proc/$p/cmdline | cut -c1-300; echo; jcmd $p GC.heap_info; jcmd $p Thread.print -l; } > "$OUT/threads-$1-$p.txt" 2>&1; done; }
sample() { while sleep 15; do { date -u +%T; free -m | sed -n 2p; for p in $(pgrep java); do echo "$p $(tr '\0' ' ' < /proc/$p/cmdline | grep -oE 'GradleDaemonMain|KotlinCompileDaemon|GradleWorkerMain|GradleWrapperMain' | head -1) $(awk '/VmRSS/{print $2}' /proc/$p/status) $(timeout 5 jstat -gcutil $p | tail -1)"; done; } >> "$OUT/samples.txt" 2>&1; done; }
sample & S=$!
rc=0
if [ -z "$LOOP" ]; then
  J="-Dorg.gradle.jvmargs=-Xmx$HEAP -Dfile.encoding=UTF-8 -XX:+UnlockDiagnosticVMOptions -Xlog:gc,gc+heap=debug,exceptions=info:file=$OUT/gc-%p.log"
  ( sleep 1320; threads a; sleep 60; threads b ) & W=$!
  timeout 1500 ./gradlew --stacktrace "$J" assembleDebug lintDebug testDebugUnitTest; rc=$?
  kill $W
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
