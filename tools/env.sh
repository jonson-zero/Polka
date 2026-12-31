# Points the build at the locally installed JDK and Android SDK. Source it: . tools/env.sh
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
if [ -z "$JAVA_HOME" ] || [ ! -x "$JAVA_HOME/bin/javac" ]; then
    JAVA_HOME="$(find "$HOME/.jdks" -maxdepth 1 -name 'jdk-21*' 2>/dev/null | sort | tail -n 1)"
    export JAVA_HOME
fi
# TagLib's build script needs cmake
_cmake="$(find "$ANDROID_HOME/cmake" -maxdepth 1 -mindepth 1 2>/dev/null | sort | tail -n 1)"
export PATH="$JAVA_HOME/bin:$_cmake/bin:$ANDROID_HOME/platform-tools:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
unset _cmake
