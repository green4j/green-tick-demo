# Demo 3. kjucon, discas, piplex

**Goal:** the platform in Kubernetes: a kjucon operator composes it, discas changes its settings live, and
piplex runs the end of day once per date from two Jenkins controllers.

Copy each block into a terminal in the root of the repository, as it is. **Every** terminal exports the
`KUBECONFIG` of the kind cluster; otherwise kubectl talks to its current context.

## Before you start

**Goal:** the tools on the machine, and Docker running with room for a kind cluster: 6 CPUs and 8 GB.

**Expected:** a version from each; `docker version` with a server version, not `Cannot connect`.

```bash
java -version 2>&1 | head -1                         # 21
docker version --format '{{.Server.Version}}'
jq --version; wscat --version                        # wscat: npm install -g wscat
kind version; kubectl version --client | head -1
```

Docker not running: `colima start --cpu 6 --memory 8`, or start Docker Desktop. TimeBase is an amd64 image, emulated
on Apple silicon.

## 0. From scratch (before the talk, ~3 min)

**Goal:** a fresh kind cluster with the images and the resources; the Jenkins controllers start meanwhile.

**Expected:** `kind-green-tick` as the context, the eight resource kinds listed, the Jenkins namespaces created.

```bash
pkill -f green4j.tick; docker compose -f deploy/docker/docker-compose.yml down -v
kind delete cluster --name green-tick
kind create cluster --config deploy/kind/cluster.yaml --kubeconfig deploy/kind/kubeconfig
export KUBECONFIG=$PWD/deploy/kind/kubeconfig; kubectl config current-context    # kind-green-tick
./gradlew -q installDist
docker build -q -t green-tick:dev -f deploy/kind/Dockerfile .
docker build -q -t green-tick-jenkins:dev -f deploy/kind/jenkins/Dockerfile .
docker pull -q finos/timebase-ce-server:6.2.34-java17; docker pull -q green4j/discas:0.0.5
kind load docker-image green-tick:dev finos/timebase-ce-server:6.2.34-java17 green4j/discas:0.0.5 \
    green-tick-jenkins:dev --name green-tick
kubectl apply -f deploy/kind/crds.yaml
kubectl api-resources --categories=green-tick     # refreshes kubectl's discovery: green-tick is known
kubectl apply -f deploy/kind/jenkins.yaml         # two controllers, separate from the platform; ready in ~2 min
```

## 1. The operator, in terminal 2

**Goal:** watch what the operator decides.

**Expected:** `TickOperator on https://127.0.0.1:<port>/, namespace default`; later, a line per component:
`ticks: TickConnector/ticks-connector-cobx waits for [...]`, `... READY`, `ticks is READY`.

```bash
export KUBECONFIG=$PWD/deploy/kind/kubeconfig     # in the root of the repository, like terminal 1
tick-operator/build/install/tick-operator/bin/tick-operator
```

Here we see who waits for whom.

## 2. kjucon: the whole platform is one resource, in two levels

**Goal:** one resource for the whole platform.

**Expected:** `discas` and then `ticks` go from `Pending`, with what they wait for, to `Ready`; `kubectl get green-tick`
lists the platform and each part, all `Ready`, and under them their StatefulSets, Deployments and Services.

discas first: a resource of its own, which the platform only uses.

```bash
kubectl apply -f deploy/kind/discas.yaml
kubectl get discas -w
```

`Ready` once its three nodes serve with a quorum. Ctrl+C.

```bash
cat deploy/kind/tickplatform.yaml
kubectl apply -f deploy/kind/tickplatform.yaml
kubectl get tickplatforms -w
```

`Pending` with what it waits for, then `Ready`. Ctrl+C.

```bash
kubectl get green-tick
kubectl get statefulsets,deployments,services
```

TickPlatform → TimeBase, TickMeta, TickConnector, ... → StatefulSet, Deployment, Service.

## 3. The same platform, the same commands

**Goal:** nothing changes for a client.

**Expected:** the instruments, the last trade of ACME, and the WebSocket frames, as on the laptop.

```bash
curl -s localhost:8080/v1/instruments
curl -s localhost:8082/v1/instruments/ACME/trades | jq -c '.[-1]'
wscat -c ws://127.0.0.1:8081/ws/v1
```
```
{"subscribe":["ACME"]}
```

Ctrl+C.

## 4. A new rate in the spec rolls the connectors alone

**Goal:** a configuration change rolls only what it touches.

**Expected:** new `ticks-connector-*` pods, every other pod as old as before; `COBX: 10 instruments at 50 messages/s`.

```bash
kubectl get pods
kubectl patch tickplatform ticks --type merge -p '{"spec":{"rate":50}}'
kubectl get pods -w
```

The new pods are `ticks-connector-*` only. Ctrl+C.

```bash
kubectl rollout status deploy/ticks-connector-cobx
kubectl logs $(kubectl get pods -l app=ticks-connector-cobx --sort-by=.metadata.creationTimestamp -o name | tail -1) \
    | grep messages/s                             # the new pod: the old one may still be stopping
```

## 5. A market out of the list: its connector goes, with everything under it

**Goal:** the composition follows the spec.

**Expected:** only `ticks-connector-cobx` among the TickConnectors and Deployments; TTNX's is back after the second
patch.

```bash
kubectl patch tickplatform ticks --type merge -p '{"spec":{"markets":["COBX"]}}'
kubectl get tickconnectors,deployments
kubectl patch tickplatform ticks --type merge -p '{"spec":{"markets":["COBX","TTNX"],"rate":20}}'
```

## 6. Deleted by hand, back on every level

**Goal:** the operator keeps what it composed.

**Expected:** the Deployment, then the TickAggregator with its Deployment, back within seconds.

```bash
kubectl delete deployment ticks-aggregator
kubectl get deployment ticks-aggregator
kubectl delete tickaggregator ticks-aggregator
kubectl get tickaggregator,deployment ticks-aggregator
```

## 7. discas: the same rate, live, with no rollout

**Goal:** the same change as in step 4, with no rollout.

**Expected:** `COBX: 50 messages/s, from discas` with the same pods as before;
`bars released 5000 ms after their minute, from discas`; `30` with a node gone; `20` once the key is deleted.

```bash
kubectl get pods
curl -s -X PUT --data-binary 50 localhost:8500/v1/kv/ticks/config/rate
kubectl logs deploy/ticks-connector-cobx | tail -1
kubectl get pods
```

`COBX: 50 messages/s, from discas`, and the same pods as before.

Bars released 5 s after their minute instead of 250 ms: fewer late trades.

```bash
curl -s -X PUT --data-binary 5000 localhost:8500/v1/kv/ticks/config/release-delay-ms
kubectl logs deploy/ticks-aggregator | tail -2
```

A node of discas goes; the settings still change.

```bash
kubectl delete pod discas-1
curl -s -X PUT --data-binary 30 localhost:8500/v1/kv/ticks/config/rate
kubectl logs deploy/ticks-connector-cobx | tail -1
```

Deleted, the key gives the services back the values they started with.

```bash
curl -s -X DELETE localhost:8500/v1/kv/ticks/config/rate
kubectl logs deploy/ticks-connector-cobx | tail -1
```

## 8. piplex: end of day exactly once

**Goal:** the end of day once per date, whichever controller starts it.

**Expected:** `{"result":"SUCCESS"}` on one controller and `{"result":"NOT_BUILT"}` on the other;
`The bars of <date> are in the history` from the report; the rerun: `did not run 'eod' because it is already
done up to <date>`.

Two Jenkins controllers, `jenkins-a` on localhost:8086 and `jenkins-b` on :8087, as if in two data centres, with
the same jobs. A consumer waits for today's end of day, holding no executor:

```bash
curl -s -X POST localhost:8087/job/report/buildWithParameters
```

Both controllers start the end of day at once:

```bash
curl -s -X POST localhost:8086/job/eod/buildWithParameters & curl -s -X POST localhost:8087/job/eod/buildWithParameters
```

One runs TickEod; the other ends `NOT_BUILT`, the lease held elsewhere. The milestone is published, and the
consumer goes on:

```bash
curl -s localhost:8086/job/eod/lastBuild/api/json | jq -c '{result}'
curl -s localhost:8087/job/eod/lastBuild/api/json | jq -c '{result}'
curl -s localhost:8087/job/report/lastBuild/consoleText | tail -3
```

Once more: the date is done, so nothing runs.

```bash
curl -s -X POST localhost:8087/job/eod/buildWithParameters; sleep 10
curl -s localhost:8087/job/eod/lastBuild/consoleText | tail -3
```

TickEod itself writes the day under a write lock of TimeBase: a writer that lost its lease cannot interleave.

## 9. Delete the platform, in reverse order

**Goal:** a clean exit; what is shared stays.

**Expected:** the parts deleted in reverse order in terminal 2; `kubectl get green-tick` lists only `discas`, which
still holds `5000`.

```bash
kubectl delete tickplatform ticks
```

In terminal 2 the tree unwinds: TickQuery, TickStream, the aggregator and the connectors first, then TickMeta
and the TimeBases; each takes its Deployment, Service or StatefulSet with it. discas stays:

```bash
kubectl get green-tick
curl -s 'localhost:8500/v1/kv/ticks/config/release-delay-ms?raw'
```

## Stop

**Goal:** leave nothing running.

**Expected:** the cluster deleted.

Ctrl+C in terminal 2.

```bash
kind delete cluster --name green-tick --kubeconfig deploy/kind/kubeconfig
```
