# Build environment: JDK, Gradle and the Android SDK. Building the image accepts the licences of the Android SDK.
FROM gradle:9.9.4-jdk21-corretto
ENV ANDROID_HOME=/opt/android-sdk
ARG CMDLINE_TOOLS=17093898
RUN mkdir -p $ANDROID_HOME/cmdline-tools \
 && curl -sSfL -o /tmp/tools.zip https://dl.google.com/android/repository/commandlinetools-linux-${CMDLINE_TOOLS}_latest.zip \
 && unzip -q /tmp/tools.zip -d $ANDROID_HOME/cmdline-tools && mv $ANDROID_HOME/cmdline-tools/cmdline-tools $ANDROID_HOME/cmdline-tools/latest \
 && rm /tmp/tools.zip \
 && yes | $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --licenses > /dev/null \
 && $ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager --install "platform-tools" "platforms;android-37.2" "build-tools;36.0.0" > /dev/null
