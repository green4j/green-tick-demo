# Demo 1. green-jelly, newa

**Goal:** two markets in, consolidated data out, with almost nothing allocated per message and every price
exact. green-jelly reads the markets' JSON and writes every response; newa serves REST and WebSocket.

Copy each block into a terminal in the root of the repository, as it is.

## Before you start

**Goal:** the tools on the machine, and Docker running: everything here starts from a stopped machine.

**Expected:** a version from each; `docker version` with a server version, not `Cannot connect`.

```bash
java -version 2>&1 | head -1                         # 21
docker version --format '{{.Server.Version}}'
jq --version; wscat --version                        # wscat: npm install -g wscat
```

Docker not running: `colima start --cpu 6 --memory 8`, or start Docker Desktop. TimeBase is an amd64 image, emulated
on Apple silicon.

## 0. From scratch

**Goal:** a clean start: no services, empty TimeBases.

**Expected:** the prompt comes back once TimeBase has started.

```bash
pkill -f green4j.tick; docker compose -f deploy/docker/docker-compose.yml down -v
rm -rf /tmp/gtd                                     # the logs of the last run
kind delete cluster --name green-tick 2>/dev/null   # part 3 takes the same localhost ports
./gradlew -q installDist
docker compose -f deploy/docker/docker-compose.yml up -d
until docker compose -f deploy/docker/docker-compose.yml logs timebase | grep -q "QuantServer started"; do sleep 1; done
```

## 1. The whole platform

**Goal:** everything up: TickMeta, a TickConnector per market, TickAggregator, TickStream, TickQuery.

**Expected:** a line from each, such as `TickMeta on http://127.0.0.1:8080/v1/help` and
`COBX: 10 instruments at 20 messages/s into ticks-<date>`.

```bash
export RATE=20; B=build/install; L=/tmp/gtd; mkdir -p $L
tick-meta/$B/tick-meta/bin/tick-meta > $L/meta.log 2>&1 &
sleep 2
MARKET=COBX tick-connector/$B/tick-connector/bin/tick-connector > $L/cobx.log 2>&1 &
MARKET=TTNX tick-connector/$B/tick-connector/bin/tick-connector > $L/ttnx.log 2>&1 &
tick-aggregator/$B/tick-aggregator/bin/tick-aggregator > $L/aggregator.log 2>&1 &
tick-stream/$B/tick-stream/bin/tick-stream > $L/stream.log 2>&1 &
tick-query/$B/tick-query/bin/tick-query > $L/query.log 2>&1 &
sleep 10; grep -hE ' on |messages/s|->' $L/*.log      # the started line of each service
```

## 2. newa: TickMeta, the service the others start from

**Goal:** the metadata the markets and the services are built on; a service is a few lines of API, and it says
what it serves.

**Expected:** `/v1/help` lists `/v1/health`, `/v1/markets`, `/v1/instruments`, and newa's `/jvm` and
`/jvm/threads`; then `["ACME","BOLT",...]`; then the heap of the service.

```bash
curl -s localhost:8080/v1/help | jq
curl -s localhost:8080/v1/instruments
curl -s localhost:8080/jvm | jq .memory.heap
```

## 3. green-jelly: the markets in TimeBase, prices exact

**Goal:** see what the TickConnectors made of the markets' JSON.

**Expected:** trades and quotes of `COBX:ACME` with prices as the market sent them, `82.49`, kept as Decimal64;
consolidated quotes of `ACME` with the market of the best bid and of the best ask; one-minute bars, the first once
the first whole minute has ended.

The TimeBase shell; paste line by line, with today's date (`date +%F`):

```bash
docker compose -f deploy/docker/docker-compose.yml run --rm tickdb
```
```
set db dxtick://timebase:8011
open ro
select * from reverse("ticks-2026-11-12") where symbol == 'COBX:ACME' limit 5
select * from reverse("bbo-2026-11-12") where symbol == 'ACME' limit 5
select * from reverse("bars-2026-11-12") where symbol == 'ACME' limit 3
quit
```

One symbol, one writer: `COBX:ACME` and `TTNX:ACME`; consolidated, `ACME`.

## 4. Bars released by the clock

**Goal:** bars by exchange time, final 250 ms after their minute.

**Expected:** a line a minute, `<time> released: 10 bars, 0 late trades so far`.

```bash
grep released $L/aggregator.log | tail -3
```

## 5. newa WebSocket: a snapshot, then every update

**Goal:** live data for a subscriber.

**Expected:** the latest `{"type":"quote",...}` and `{"type":"bar",...}` at once, then quotes and trades as they
happen, a bar a minute.

```bash
wscat -c ws://127.0.0.1:8081/ws/v1
```
```
{"subscribe":["ACME"]}
```

Ctrl+C to leave.

## 6. kill -9 the aggregator

**Goal:** what a crash costs.

**Expected:** after a minute a new `released` line: TickAggregator goes on from the current minute. Nothing keeps
the day, which is part 2.

```bash
pkill -9 -f TickAggregator
tick-aggregator/$B/tick-aggregator/bin/tick-aggregator >> $L/aggregator.log 2>&1 &
sleep 65; grep released $L/aggregator.log | tail -2
```

It goes on from the current minute. But where is trade 1234 of TTNX? The bars of 10:31? Nothing keeps the day.

## Stop

**Goal:** leave nothing running.

**Expected:** no services, no TimeBase containers.

```bash
pkill -f green4j.tick
docker compose -f deploy/docker/docker-compose.yml down -v
```
