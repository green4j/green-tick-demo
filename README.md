# Green Tick Demo

A small market data platform that shows the [green4j](https://github.com/green4j) libraries at work. The code
is kept minimal, so that what each library does stays in view. The slides are in
[slides/green-tick-demo.pptx](slides/green-tick-demo.pptx), the commands of the demos in [demo/](demo).

```
market COBX  ─JSON─► TickConnector ─┐                       ┌─► TickStream ──► WebSocket
                                    ├─► TimeBase: the day ◄─┼─► TickAggregator: consolidated quotes, bars
market TTNX  ─JSON─► TickConnector ─┘                       ├─► TickQuery: the day in memory ──► REST
                                                            └─► end of day ──► TimeBase: history
                     TickMeta: markets and instruments
```

TimeBase is the record and the only way between the services. TickAggregator keeps what is current and
writes it back to TimeBase; it serves nothing itself.

## The libraries

What each library is for, and which of its features the platform puts to work. The platform grows in three
parts, one per part of the talk.

### Part 1. Near-zero garbage at the edge

Two markets in, consolidated data out, with almost nothing allocated per message and prices exact, with no
`double`. Near zero, not zero: Netty allocates its buffers, and a few paths allocate too.

* **[green-jelly](https://github.com/green4j/green-jelly)**: a JSON parser and generator with near-zero
  garbage, not an object mapper.
  * One pass over UTF-8 bytes, with no copy and no intermediate strings: the TickConnectors read the markets'
    JSON this way.
  * A listener instead of a mapper: no DTOs, no reflection.
  * Numbers as mantissa and exponent, so a price never passes through `double`; the project keeps them as Decimal64.
  * A streaming generator that writes REST responses and WebSocket messages straight to the output buffer.
* **[newa](https://github.com/green4j/newa)**: a minimalistic REST and WebSocket server on Netty.
  * A server in a few lines; the API is the only thing you write, and it describes itself at `/v1/help`.
  * JSON written in UTF-8 straight into the response buffer.
  * WebSocket subscriptions: a snapshot, then every update in order, with an explicit policy for a slow
    subscriber, and text frames read with no `String` per frame.
  * `Life`: a service and its sources open together and close together on shutdown.
* **[TimeBase CE](https://github.com/finos/TimeBase-CE)** (not a green4j library): the time-series store
  everything goes through. The TickConnectors write the raw day stream with a loader; TickAggregator reads it
  with a live cursor and writes its results to streams of its own; TickStream reads those. A symbol of a stream
  has one writer: two loaders writing the same symbol at once make a live cursor miss messages.

### Part 2. The day in memory

TimeBase is the record. A separate TickQuery accumulates the day from it and answers from memory; the
day does not fit in the heap.

* **[d4m](https://github.com/green4j/d4m)**: in-memory collections with eviction to disk, for data bigger than
  the heap. Hot data stays in memory, cold data goes to memory-mapped files, and entries are read in place
  with flyweights.
  * `d4m-kv`: a tiered key-value store, here a trade by market and id.
  * `d4m-sequence`: entries ordered by a key, here trades and bars by exchange time. A late trade is
    inserted in place, and readers keep their snapshot meanwhile.
  * `d4m-queue`: a single-producer, single-consumer queue that overflows to disk, here in TickConnector:
    a burst TimeBase cannot write at once waits there, and the connector keeps reading its market.

### Part 3. Into the cluster

An operator on kind, settings changed live with no rollout, and end of day exactly once.

* **[kjucon](https://github.com/green4j/kjucon)**: a minimalistic framework for Kubernetes controllers.
  * The reconcile loop is solved: shared informers, a work queue, retries with back-off, finalizers.
  * A custom resource is declared as a composition of what it owns: dependency order, server-side apply,
    readiness the way kstatus judges it, a rollout when the config changes, pruning.
* **[discas](https://github.com/green4j/discas)**: a small replicated coordination store on CASPaxos, embedded
  or standalone, with no dependencies.
  * Get and watch: the rate of the markets and the release delay of the bars change live, with no rollout.
  * Lease locks, compare-and-set and fencing tokens: what piplex keeps its state with.
* **[piplex](https://github.com/green4j/piplex)**: coordination for Jenkins pipelines that may run on several
  controllers, on top of discas.
  * Exclusive runs: end of day never runs twice at once.
  * Milestones: a date that is done is never redone, and a consumer waits for it.

## Functions

* **TickMeta:** the markets (`COBX`, `TTNX`) and the instruments, hard-coded:
  `GET /v1/markets`, `GET /v1/instruments`.
* **TickConnectors**, one per market. Each reads the JSON of its market, here a simulated one, and writes
  trades and quotes, with their exchange times, to the raw day stream in TimeBase, under the symbol of the
  instrument on its market, `COBX:ACME`. The services that work across the markets read it as `ACME`:

  ```json
  {"type":"trade","id":1234,"instrument":"ACME","price":"101.25","size":100,"time":1731400000000}
  {"type":"quote","instrument":"ACME","bid":"101.20","ask":"101.30","time":1731400000000}
  ```

  A trade the market reports late, behind its exchange time, carries `"flags":["LATE_ARRIVAL"]`.

* **TickAggregator:** keeps what is current across both markets and writes it to TimeBase; it serves nothing.
  * The consolidated quote: the best bid and ask of the two markets and the spread.
  * One-minute trade bars by exchange time. The bar of a minute is released when the clock passes the end of
    the minute plus 250 ms; a trade that comes later for a released minute is ignored and counted as late.
* **TickStream:** WebSocket. Subscribe to instruments, get a snapshot, then consolidated quotes, trades and
  released bars, each with its exchange time, as they appear in TimeBase.
* **TickQuery:** the whole day from TimeBase, kept in d4m and read from memory:
  `GET /v1/markets/{market}/trades/{id}`, `GET /v1/instruments/{id}/trades?from=&to=`,
  `GET /v1/instruments/{id}/bars?from=&to=`.
* **End of day:** the day's bars recomputed from every trade, the late ones included, and written to a second,
  standalone TimeBase that holds the history, under a write lock of TimeBase: while it is held, the server
  refuses any other writer. In Kubernetes it is a Jenkins job on two controllers, each in a namespace of its own
  as if in a data centre of its own; piplex runs it once per business date, on whichever controller takes the
  lease first, publishes a milestone when the date is done, and a consumer job waits for it.
* **TickOperator:** the whole platform as one `TickPlatform` resource in Kubernetes, in two levels. A
  `TickPlatform` is composed of the resources of its parts - two `TimeBase`s, `TickMeta`, a `TickConnector` per
  market, `TickAggregator`, `TickStream`, `TickQuery` - applied in dependency order; each of those is composed of
  its StatefulSet or Deployment, Service and ConfigMap by a controller of its own. A new rate rolls the
  TickConnectors alone, a market taken out of the list takes its TickConnector and everything under it with it,
  and deleting the platform unwinds the tree in reverse order.
* **Live settings:** `ticks/config/rate` and `ticks/config/release-delay-ms` in a discas cluster, watched by the
  TickConnectors and TickAggregator and applied at once, with no restart. The cluster is a `Discas` resource of
  its own: platforms and the end-of-day pipelines share it, and its state outlives any platform.

Prices are exact decimals from the market's JSON to every output: Decimal64 (DFP) in TimeBase and in memory, with the scale
they came with, so `"101.20"` goes out as `"101.20"`.

## Structure

One module per service.

```
tick-schema/        the messages of the streams, shared by all services
tick-meta/          markets and instruments, hard-coded            part 1
tick-connector/     TickConnector and the simulated market         part 1
tick-aggregator/    consolidated quotes and bars into TimeBase     part 1; live settings in part 3
tick-stream/        WebSocket subscriptions                        part 1
tick-query/         the day in memory                              part 2
tick-eod/           end of day                                     part 2
tick-operator/      the Kubernetes operator                        part 3
deploy/docker/      the two TimeBases for local runs
deploy/kind/        the kind cluster, the images, the resources of the operator, the two Jenkins controllers
demo/               the commands of the three demos
slides/             the deck: the project, then each library and how it is used
```

The commands of the three demos, one per part of the talk, are in [demo/](demo): each starts from scratch.

## Running

Requires JDK 21 and Docker.

```bash
./gradlew build installDist
docker compose -f deploy/docker/docker-compose.yml up -d          # TimeBase on :8011, the history on :8012

tick-meta/build/install/tick-meta/bin/tick-meta                   # on :8080
curl -s localhost:8080/v1/instruments                             # or: wget -qO- localhost:8080/v1/instruments

MARKET=COBX tick-connector/build/install/tick-connector/bin/tick-connector  # RATE=20 messages/s
MARKET=TTNX tick-connector/build/install/tick-connector/bin/tick-connector

tick-aggregator/build/install/tick-aggregator/bin/tick-aggregator
tick-stream/build/install/tick-stream/bin/tick-stream             # ws://127.0.0.1:8081/ws/v1
tick-query/build/install/tick-query/bin/tick-query                # on :8082

curl -s localhost:8082/v1/markets/COBX/trades/43200001            # an id of a trade, e.g. one wscat showed
curl -s localhost:8082/v1/instruments/ACME/trades                 # the day, in exchange-time order
curl -s "localhost:8082/v1/instruments/ACME/bars?from=1794488220000"

tick-eod/build/install/tick-eod/bin/tick-eod                      # DAY=2026-11-12, today by default
```

End of day writes the day's bars to `bars-<day>` in the history TimeBase, replacing what an earlier run wrote,
and prints the live bars that the late trades changed.

To watch an instrument live, connect with [wscat](https://github.com/websockets/wscat) and subscribe:

```bash
npx wscat -c ws://127.0.0.1:8081/ws/v1
> {"subscribe":["ACME"]}
```

To see a burst TimeBase cannot write at once, pause it under load: TickConnector keeps reading its market, the
queue grows in memory and then on disk, and drains when TimeBase is back.

```bash
docker compose -f deploy/docker/docker-compose.yml pause timebase      # COBX: 15230 messages wait for TimeBase
docker compose -f deploy/docker/docker-compose.yml unpause timebase
```

To look into the streams, use the TimeBase shell:

```bash
docker compose -f deploy/docker/docker-compose.yml run --rm tickdb
==> set db dxtick://timebase:8011
==> open ro
==> select * from reverse("ticks-2026-11-12") where symbol == 'COBX:ACME' limit 10
==> select * from reverse("bbo-2026-11-12") where symbol == 'ACME' limit 10
==> select * from "bars-2026-11-12" where symbol == 'ACME'
```

### In Kubernetes

Requires [kind](https://kind.sigs.k8s.io) and kubectl as well. The cluster gets a kubeconfig of its own, so
nothing here touches the current kubectl context; every terminal exports it.

```bash
kind create cluster --config deploy/kind/cluster.yaml --kubeconfig deploy/kind/kubeconfig
export KUBECONFIG=$PWD/deploy/kind/kubeconfig

./gradlew installDist
docker build -t green-tick:dev -f deploy/kind/Dockerfile .         # every service in one image
docker pull finos/timebase-ce-server:6.2.34-java17; docker pull green4j/discas:0.0.5
docker build -t green-tick-jenkins:dev -f deploy/kind/jenkins/Dockerfile .   # Jenkins, piplex and TickEod
kind load docker-image green-tick:dev finos/timebase-ce-server:6.2.34-java17 green4j/discas:0.0.5 \
    green-tick-jenkins:dev --name green-tick

kubectl apply -f deploy/kind/crds.yaml                           # TickPlatform and its parts
kubectl api-resources --categories=green-tick                    # refreshes kubectl's discovery
tick-operator/build/install/tick-operator/bin/tick-operator      # in a terminal of its own

kubectl apply -f deploy/kind/discas.yaml                         # the live settings, on localhost:8500
kubectl apply -f deploy/kind/tickplatform.yaml
kubectl get tickplatforms -w                                      # Pending, with what it waits for; then Ready
kubectl get green-tick                                            # every level: the platform and its parts
```

TickMeta, TickStream and TickQuery are on the same localhost ports as above, so the same `curl` and `wscat`
work. Then:

```bash
kubectl patch tickplatform ticks --type merge -p '{"spec":{"rate":50}}'           # the TickConnectors roll
kubectl patch tickplatform ticks --type merge -p '{"spec":{"markets":["COBX"]}}'  # TTNX's is pruned
kubectl delete deployment ticks-aggregator                                         # TickAggregator brings it back
kubectl delete tickaggregator ticks-aggregator                                     # TickPlatform brings it back
curl -X PUT --data-binary 50 localhost:8500/v1/kv/ticks/config/rate                # live, no rollout
curl -X PUT --data-binary 5000 localhost:8500/v1/kv/ticks/config/release-delay-ms  # bars at :05 after the minute
curl -X DELETE localhost:8500/v1/kv/ticks/config/rate                              # back to the rate it started with
kubectl apply -f deploy/kind/jenkins.yaml                     # two controllers, localhost:8086 and :8087
curl -X POST localhost:8087/job/report/buildWithParameters    # waits for the end of day of today
curl -X POST localhost:8086/job/eod/buildWithParameters & curl -X POST localhost:8087/job/eod/buildWithParameters
                                                              # one runs it, the other ends NOT_BUILT
kubectl delete tickplatform ticks                                                  # all of it, in reverse order
kind delete cluster --name green-tick
```

## License

MIT. See [LICENSE](LICENSE).
