#!/usr/bin/env python3
"""Bounded TfL subscription test across operator-controlled HTTP CONNECT proxies."""
import argparse
import base64
import http.client
import os
import ssl
import sys
import time
from urllib.parse import quote, urlencode, urlsplit


def connection(proxy):
    context = ssl.create_default_context()
    if proxy == "direct":
        return http.client.HTTPSConnection("api.tfl.gov.uk", timeout=20, context=context)
    address = urlsplit(proxy)
    if address.scheme != "http" or not address.hostname or address.path not in ("", "/") or address.query or address.fragment:
        raise ValueError("Use an http:// CONNECT proxy URL or direct")
    headers = {}
    if address.username is not None:
        from urllib.parse import unquote
        credentials = f"{unquote(address.username)}:{unquote(address.password or '')}"
        headers["Proxy-Authorization"] = "Basic " + base64.b64encode(credentials.encode()).decode()
    client = http.client.HTTPSConnection(address.hostname, address.port or 80, timeout=20, context=context)
    client.set_tunnel("api.tfl.gov.uk", 443, headers)
    return client


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--proxies-file", required=True, help="One HTTP CONNECT proxy URL or direct per line")
    parser.add_argument("--count", type=int, default=10, help="Total requests, maximum 500")
    parser.add_argument("--rpm", type=int, default=60, help="Aggregate target requests/minute, maximum 500")
    parser.add_argument("--journey-from", help="Optional TfL station ID or coordinates")
    parser.add_argument("--journey-to", help="Optional TfL station ID or coordinates")
    parser.add_argument("--run", action="store_true", help="Actually send requests")
    args = parser.parse_args()
    if not 1 <= args.count <= 500 or not 1 <= args.rpm <= 500:
        parser.error("count and rpm must be between 1 and 500")
    if bool(args.journey_from) != bool(args.journey_to):
        parser.error("Provide both journey endpoints")
    try:
        with open(args.proxies_file, encoding="utf-8") as source:
            proxies = [line.strip() for line in source if line.strip() and not line.lstrip().startswith("#")]
        if not proxies:
            parser.error("Proxy file is empty")
        # Validate configuration without connecting.
        for proxy in proxies:
            connection(proxy).close()
    except (OSError, ValueError):
        parser.error("Could not read or validate proxy configuration")
    if not args.run:
        print(f"Dry run: {args.count} requests at {args.rpm} RPM across {len(proxies)} egress slots. Add --run to send.")
        return 0
    key = os.environ.get("TFL_SUBSCRIPTION_KEY", "").strip()
    if not key:
        parser.error("Set TFL_SUBSCRIPTION_KEY in the environment")
    if args.journey_from:
        path = "/Journey/JourneyResults/" + quote(args.journey_from, safe=",.") + "/to/" + quote(args.journey_to, safe=",.")
    else:
        path = "/StopPoint/Meta/Modes"
    path += "?" + urlencode({"subscription-key": key})
    start = time.monotonic()
    for index in range(args.count):
        # Pace globally, including after slow requests. Never catch up in a burst.
        if index:
            time.sleep(60 / args.rpm)
        client = None
        try:
            client = connection(proxies[index % len(proxies)])
            client.request("GET", path, headers={"Accept": "application/json", "User-Agent": "MetroMayhem-quota-test/1"})
            response = client.getresponse()
            status = response.status
            retry = response.getheader("Retry-After", "")
            response.read()
            print(f"{index + 1} slot={index % len(proxies) + 1} HTTP {status}" +
                  (f" Retry-After={retry}" if retry else ""), flush=True)
            if status == 429 or not 200 <= status < 300:
                print("Stopped. Respect the server cooldown before running again.", file=sys.stderr)
                return 1
        except (OSError, ValueError, http.client.HTTPException):
            # Exceptions can contain proxy credentials or request URLs.
            print("Connection failed; test stopped. Check proxy configuration privately.", file=sys.stderr)
            return 1
        finally:
            if client:
                client.close()
    print(f"Completed {args.count} requests in {time.monotonic() - start:.1f}s.")
    return 0


if __name__ == "__main__":
    sys.exit(main())
