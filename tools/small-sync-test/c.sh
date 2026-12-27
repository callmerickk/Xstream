cd /tmp/t; S=/tmp/sync/app/src/main/java/com/example/streamnest; cp $S/{SmallSync,DbLive,SmallCloud,Cloud}.kt src/
rm -rf out; java -Xmx3g -cp $(cat all) org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -Xplugin=/tmp/t/ser.jar -no-stdlib -no-reflect -cp $(cat cp) -d out stub src 2>&1 | grep -v "Picked up" | grep -A3 "error\|exception" | cut -c1-240 | head -${1:-50}
mkdir -p out/META-INF/services; echo kotlinx.coroutines.test.MF > out/META-INF/services/kotlinx.coroutines.internal.MainDispatcherFactory
