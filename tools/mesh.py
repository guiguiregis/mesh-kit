#!/usr/bin/env python3
"""Talk to a Meshline home-cloud. Useful while a broker is provisioning.

Examples:
  python3 tools/mesh.py brokers
  python3 tools/mesh.py publish --broker <id> --topic payments/cards/auth --payload '{"ok":true}'
  python3 tools/mesh.py watch --operation <id>
"""

import argparse
import json
import os
import sys
import time
import urllib.error
import urllib.request

BASE = os.environ.get("MESHLINE_API_URL", "http://127.0.0.1:7410")


def request(method, path, body=None, headers=None):
    data = None if body is None else json.dumps(body).encode()
    req = urllib.request.Request(BASE + path, data=data, method=method)
    req.add_header("Accept", "application/json")
    if body is not None:
        req.add_header("Content-Type", "application/json")
    for key, value in (headers or {}).items():
        req.add_header(key, value)
    try:
        with urllib.request.urlopen(req) as response:
            raw = response.read().decode()
            return response.status, json.loads(raw) if raw else None
    except urllib.error.HTTPError as error:
        detail = error.read().decode()
        print(detail, file=sys.stderr)
        raise SystemExit(error.code)


def brokers(_args):
    status, page = request("GET", "/api/v1/brokers?pageSize=50")
    for broker in page["items"]:
        print(f"{broker['actualState']:13} {broker['provider']:12} {broker['region']:28} {broker['name']:20} {broker['id']}")
    return status


def publish(args):
    status, body = request(
        "POST",
        f"/api/v1/brokers/{args.broker}/messages",
        {"topic": args.topic, "payload": args.payload},
    )
    print(json.dumps(body, indent=2))
    return status


def watch(args):
    while True:
        status, body = request("GET", f"/api/v1/operations/{args.operation}")
        print(f"{body['status']:10} {body['phase']:12} {body['progress']:3}%")
        if body["status"] in ("SUCCEEDED", "FAILED"):
            return status
        time.sleep(0.8)


def main():
    parser = argparse.ArgumentParser(description="Meshline home-cloud helper")
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("brokers")
    pub = sub.add_parser("publish")
    pub.add_argument("--broker", required=True)
    pub.add_argument("--topic", required=True)
    pub.add_argument("--payload", required=True)
    seen = sub.add_parser("watch")
    seen.add_argument("--operation", required=True)
    args = parser.parse_args()
    {"brokers": brokers, "publish": publish, "watch": watch}[args.command](args)


if __name__ == "__main__":
    main()
