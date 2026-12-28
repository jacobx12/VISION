set -eu
tc="${ANDROID_TOOLCHAIN_ROOT:?}"
jar="${GSON_JAR:-extras/gson-2.10.jar}"
cp="build/classes:$jar:$tc/sdk/platforms/android-34/android.jar"
mkdir -p tmp-http
java -m jdk.compiler/com.sun.tools.javac.Main -cp "$cp" -d tmp-http checks/http/*.java
java -cp "tmp-http:$cp" sk.vision.assistant.TestModelHttp
