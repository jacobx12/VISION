set -eu
tc="${ANDROID_TOOLCHAIN_ROOT:?Set ANDROID_TOOLCHAIN_ROOT to the directory containing sdk}"
mkdir -p "$tc/abiclasses"
java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -cp "$tc/sdk/platforms/android-34/android.jar:deps/kotlin-stdlib.jar" -d "$tc/abiclasses" $(find checks/abi -name '*.java')
