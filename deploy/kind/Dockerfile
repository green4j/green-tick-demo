# One image with every service; the TickPlatform picks the command of each container.
#   ./gradlew installDist && docker build -t green-tick:dev -f deploy/kind/Dockerfile .
# a JDK: the TimeBase client compiles its codecs at run time
FROM eclipse-temurin:21-jdk
COPY tick-meta/build/install/tick-meta /opt/green-tick/tick-meta
COPY tick-connector/build/install/tick-connector /opt/green-tick/tick-connector
COPY tick-aggregator/build/install/tick-aggregator /opt/green-tick/tick-aggregator
COPY tick-stream/build/install/tick-stream /opt/green-tick/tick-stream
COPY tick-query/build/install/tick-query /opt/green-tick/tick-query
COPY tick-eod/build/install/tick-eod /opt/green-tick/tick-eod
