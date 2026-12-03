"""Open-loop load test of a guest opening https://funnyapp.canh-labs.com/v/48.

Each stage sends a fixed request rate (stays under the fail2ban rate-limit jail).
A "visit" = the requests a guest browser makes for /v/48 (POST /view skipped so view counts stay clean).
Stops early when error rate > 5% or p95 > 8 s in a stage.

Run:  python -I scripts/loadtest/loadtest_v48.py [--stages 25:60,50:60] [--bursts 50,100] [--no-stages]
Report: docs/reports/load-test-2026-12-03-v48.md. Asset hashes and the HLS id change with each build/video:
take them from the browser Network tab before running. Stay under the nginx rate-limit jail unless the
test IP is whitelisted for the run, or the test IP gets banned.
"""
import asyncio, random, statistics, sys, time
import aiohttp

APP = "https://funnyapp.canh-labs.com"
API = "https://canh-labs.com/api/v1/funny-app"
HLS = f"{API}/video-stream/hls/1QFua-AIxEkPiEWckbfURFUOjWWsJQv6f"

VISIT = [
    ("page",        "GET", f"{APP}/v/48", None),
    ("js",          "GET", f"{APP}/assets/index-zkHyTp3_.js", None),
    ("css",         "GET", f"{APP}/assets/index-BAgsPYVu.css", None),
    ("list",        "GET", f"{API}/video-stream/list", None),
    ("payconfig",   "GET", f"{API}/payments/config", None),
    ("reaction",    "GET", f"{API}/videos/48/reaction", None),
    ("playlist",    "GET", f"{HLS}/playlist.m3u8", None),
    ("seg0",        "GET", f"{HLS}/seg_0.ts", None),
    ("seg1",        "GET", f"{HLS}/seg_1.ts", None),
    ("range-next",  "GET", f"{API}/video-stream/stream/1biqjNeaNm0otvGoLiO_KHcAk3w5HnUh3", {"Range": "bytes=0-1048575"}),
]
STAGES = [(5, 60), (10, 60), (13, 60)]  # (requests/second, seconds); override: --stages 25:60,50:60
BURSTS = []  # visitors that open the link in the same instant; override: --bursts 50,100


async def one(session, name, method, url, headers, results):
    t0 = time.perf_counter()
    status, nbytes = 0, 0
    try:
        async with session.request(method, url, headers=headers) as r:
            status = r.status
            async for chunk in r.content.iter_chunked(65536):
                nbytes += len(chunk)
    except Exception as e:  # timeout / reset
        status = type(e).__name__
    results.append((name, status, time.perf_counter() - t0, nbytes))


def pct(xs, p):
    xs = sorted(xs)
    return xs[min(len(xs) - 1, int(len(xs) * p))] if xs else 0


async def stage(session, rps, secs):
    results, tasks = [], []
    start = time.perf_counter()
    i = 0
    while (now := time.perf_counter() - start) < secs:
        name, m, url, h = VISIT[i % len(VISIT)]
        tasks.append(asyncio.create_task(one(session, name, m, url, h, results)))
        i += 1
        await asyncio.sleep(max(0, i / rps - (time.perf_counter() - start)))
    await asyncio.gather(*tasks)
    lat = [r[2] for r in results]
    ok = [r for r in results if isinstance(r[1], int) and r[1] < 400]
    err = len(results) - len(ok)
    mb = sum(r[3] for r in results) / 1e6
    print(f"\n== {rps} req/s x {secs}s: {len(results)} req, errors {err} ({100*err/len(results):.1f}%), "
          f"p50 {pct(lat,.5)*1000:.0f}ms p95 {pct(lat,.95)*1000:.0f}ms max {max(lat)*1000:.0f}ms, {mb:.0f} MB")
    by = {}
    for n, s, d, _ in results:
        by.setdefault(n, []).append((s, d))
    for n, rows in by.items():
        ds = [d for _, d in rows]
        bad = [s for s, _ in rows if not (isinstance(s, int) and s < 400)]
        print(f"   {n:11s} n={len(rows):3d} p50={pct(ds,.5)*1000:6.0f}ms p95={pct(ds,.95)*1000:6.0f}ms"
              f"{'  ERR ' + str(sorted(set(map(str, bad)))) if bad else ''}")
    sys.stdout.flush()
    return err / len(results), pct(lat, .95)


async def burst(session, visitors):
    """N visitors open the link at the same moment: every visitor sends its whole visit concurrently."""
    results = []
    t0 = time.perf_counter()
    await asyncio.gather(*(one(session, n, m, u, h, results) for _ in range(visitors) for n, m, u, h in VISIT))
    wall = time.perf_counter() - t0
    lat = [r[2] for r in results]
    err = sum(1 for r in results if not (isinstance(r[1], int) and r[1] < 400))
    codes = sorted({str(r[1]) for r in results if not (isinstance(r[1], int) and r[1] < 400)})
    print(f"\n== burst {visitors} visitors ({len(results)} req at once): done in {wall:.1f}s, errors {err} "
          f"({100*err/len(results):.1f}%){' ' + str(codes) if codes else ''}, p50 {pct(lat,.5)*1000:.0f}ms "
          f"p95 {pct(lat,.95)*1000:.0f}ms max {max(lat)*1000:.0f}ms")
    sys.stdout.flush()
    return err / len(results), pct(lat, .95)


def parse_args():
    global STAGES, BURSTS
    args = sys.argv[1:]
    if "--no-stages" in args:
        STAGES = []
    for i, flag in enumerate(args[:-1]):
        if flag == "--stages":
            STAGES = [tuple(int(x) for x in st.split(":")) for st in args[i + 1].split(",") if st]
        elif flag == "--bursts":
            BURSTS = [int(x) for x in args[i + 1].split(",") if x]


async def main():
    parse_args()
    timeout = aiohttp.ClientTimeout(total=30)
    conn = aiohttp.TCPConnector(limit=200, ttl_dns_cache=300)
    async with aiohttp.ClientSession(timeout=timeout, connector=conn,
                                     headers={"User-Agent": "funnyapp-loadtest/1.0"}) as s:
        for rps, secs in STAGES:
            err, p95 = await stage(s, rps, secs)
            if err > 0.05 or p95 > 8:
                print("STOP: error rate or p95 over limit")
                return
        for n in BURSTS:
            err, p95 = await burst(s, n)
            if err > 0.05 or p95 > 8:
                print("STOP: error rate or p95 over limit")
                return
            await asyncio.sleep(20)

asyncio.run(main())
