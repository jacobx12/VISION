set -eu
cp="build/classes:$ANDROID_TOOLCHAIN_ROOT/sdk/platforms/android-34/android.jar"
mkdir -p tmp-pool
java -m jdk.compiler/com.sun.tools.javac.Main -cp "$cp" -d tmp-pool checks/pool/*.java
java -cp "tmp-pool:$cp" sk.vision.assistant.Probe
