# A Jenkins controller of the end-of-day pipeline: piplex, Configuration as Code, and TickEod.
#   ./gradlew installDist && docker build -t green-tick-jenkins:dev -f deploy/kind/jenkins/Dockerfile .
FROM jenkins/jenkins:2.568.3-lts-jdk21
ENV JAVA_OPTS="-Xmx512m -Djenkins.install.runSetupWizard=false"
RUN jenkins-plugin-cli --plugins workflow-aggregator configuration-as-code job-dsl \
    "piplex:0.0.3:https://github.com/green4j/piplex/releases/download/v0.0.3/piplex-0.0.3.hpi"
COPY tick-eod/build/install/tick-eod /opt/green-tick/tick-eod
