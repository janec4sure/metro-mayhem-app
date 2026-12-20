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
