# TfL authentication investigation

On 20 December 2026 we compared the Modes endpoint using no key, the
configured app_key and an intentionally invalid app_key. The first two
returned HTTP 200. The invalid key returned HTTP 429 with
"Invalid app_key is provided." This is evidence that TfL distinguished the
configured key from an invalid one. The anonymous endpoint also succeeded,
so a 200 alone does not establish the subscribed quota.

Journey requests subsequently returned HTTP 429 with an HTML "Request
blocked" page and Retry-After: 120. Primary and backup requests received
similar blocks. The page included an IP address and Ray IDs. This suggests
an edge/network-facing limiter, possibly shared across keys, but does not
establish the exact rule or quota. Later Modes checks succeeded; that does
not confirm Journey recovery.

TfL's [API products page](https://api-portal.tfl.gov.uk/products) describes
subscription-key access and published quota tiers. The app's App key mode
sends app_key as a query parameter; Subscription key mode sends
subscription-key. Check the subscription in the TfL portal for its quota.

The temporary comparison and response capture have been removed from the
app. Avoid repeated authentication probes during a cooldown. No credentials,
IP addresses or raw response bodies are retained in this document.

## Controlled multi-egress test

`tools/test-tfl-egress.py` sends a bounded, globally paced subscription test
through HTTP CONNECT proxies you operate or are authorized to use. Each proxy
must have its own public outbound IP if the goal is to compare IPs. The tool
round-robins slots and stops on any error, including 429. It never retries a
blocked request through another proxy. It does not provision servers or verify
their public IPs. A successful test alone cannot identify the limiter.

Create a private file outside the repository with one `http://host:port`
proxy URL per line. Optional proxy credentials can be included in the URL.
Use `direct` for the current connection. Protect the file and do not commit it.
Set `TFL_SUBSCRIPTION_KEY` in your shell environment. The default is a dry run.

```sh
python3 tools/test-tfl-egress.py --proxies-file /private/tmp/tfl-proxies --count 10 --rpm 60
python3 tools/test-tfl-egress.py --proxies-file /private/tmp/tfl-proxies --count 10 --rpm 60 --run
```

Add `--journey-from ID --journey-to ID` to test Journey instead of Modes.
Use a small test first. Increase the rate only within your subscription and
TfL's permitted usage. A 500-request run is not necessary to establish that
a key is recognized. Proxy operators can see the destination host and timing.

## In-app proxy routing

Settings → TfL connection → Configure TfL proxies accepts the Webshare
IP:port:username:password text file. Selecting a file validates its entries.
Enable or disable routing independently of the saved session list. The test
uses the configured list even when normal proxy routing is disabled.
Enabling it routes TfL requests through
the configured endpoints for the current app session. The list is held in
memory and must be imported again after restarting the app. Map tiles and
other services are unaffected.

Android uses OkHttp CONNECT authentication. iOS uses a dedicated ephemeral
URLSession with HTTP and HTTPS proxy settings and system TLS validation.
The iOS implementation checks task metrics for a proxy connection. Both
platforms stop proxy routing after a TfL 429 until the shared cooldown ends.
The test screen supports the same proxy list on both platforms.

A successful Modes test does not establish the Journey quota or prove that
TfL applies a particular limit per IP. Use the Journey test for a closer
comparison with planning traffic, within the subscribed allowance.
