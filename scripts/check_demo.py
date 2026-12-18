#!/usr/bin/env python3
"""Check the local FixHere demo. Creates a fictional report unless --verify-only."""

import argparse
import json
import os
from html.parser import HTMLParser
from pathlib import Path
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import HTTPRedirectHandler, HTTPCookieProcessor, ProxyHandler, Request, build_opener
from uuid import UUID

ORIGIN = "http://127.0.0.1:15173"
API = "/api/v1"
REPORTS = API + "/reports"
TICKETS = API + "/tickets"
SUMMARIES = API + "/ticket-summaries"
DEMO = Path(__file__).resolve().parents[1] / ".demo-v3"
SAVED = DEMO / "check-id.txt"
COMMENT = "补充说明：靠窗的第二盏灯，白天也在闪烁。"


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


class LoginPage(HTMLParser):
    csrf = None

    def handle_starttag(self, tag, attrs):
        fields = dict(attrs)
        if tag == "input" and fields.get("name") == "_csrf":
            self.csrf = fields.get("value")


def check(ok, message):
    if not ok:
        raise SystemExit("FAIL: " + message)


def main():
    parser = argparse.ArgumentParser(description=__doc__, allow_abbrev=False)
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--verify-only", action="store_true", help="Recheck the saved report without business writes")
    modes.add_argument("--manual", action="store_true", help="Only with AI disabled on the backend, verify fallback")
    modes.add_argument("--live", action="store_true", help="Only when authorized, send one assistance request")
    args = parser.parse_args()
    check((DEMO / "login.txt").is_file(), "Start the v3 demo with python3 scripts/demo.py")
    if args.verify_only:
        check(SAVED.is_file(), "Run the v3 check once without --verify-only to save a ticket first")
    password = (DEMO / "login.txt").read_text().rstrip("\r\n")
    check(password, "Missing demo password")
    client = build_opener(ProxyHandler({}), HTTPCookieProcessor(), NoRedirect())

    def call(path, method="GET", data=None, expected=200, headers=None):
        headers = dict(headers or {})
        if isinstance(data, dict):
            headers["Content-Type"] = "application/json"
            data = json.dumps(data).encode()
        request = Request(ORIGIN + path, data=data, headers=headers, method=method)
        try:
            response = client.open(request, timeout=75)
        except HTTPError as error:
            response = error
        with response:
            check(response.code == expected, f"{method} {path} returned {response.code}, expected {expected}")
            if path == "/login" and method == "GET":
                check(response.headers.get("X-FixHere-Demo-Version") == "3", "Expected the v3 demo server")
                mode = response.headers.get("X-FixHere-Demo")
                check(mode in ("manual", "ai-enabled"), "Expected a FixHere demo server")
                check(not args.manual or mode == "manual", "Refusing to call AI while checking manual mode")
                check(not args.live or mode == "ai-enabled", "Live test needs a demo started with --campus")
            if expected == 302:
                return response.headers.get("Location")
            if expected in (200, 201):
                body = response.read()
                return json.loads(body) if path.startswith(API) else body.decode()

    def login():
        call(REPORTS + "/options", expected=401)
        page = LoginPage()
        page.feed(call("/login", headers={"Accept": "text/html"}))
        check(page.csrf, "Missing login CSRF token")
        form = urlencode({"username": "demo", "password": password, "_csrf": page.csrf}).encode()
        target = call("/login", "POST", form, 302)
        check(target in ("/reports", ORIGIN + "/reports"), "Unexpected login redirect")
        csrf = call(REPORTS + "/csrf")
        return {csrf["headerName"]: csrf["token"]}

    def logout():
        call("/logout", "POST", expected=302, headers=auth)
        call(TICKETS + "/mine", expected=401)

    def items(resource, **filters):
        page = 0
        while True:
            query = urlencode(dict(filters, page=page, size=100))
            result = call(f"{resource}?{query}")
            yield from result["items"]
            page += 1
            if page >= result["totalPages"]:
                return

    def find_ticket(resource, **filters):
        for ticket in items(resource, **filters):
            if ticket["id"] == ticket_id:
                return ticket
        raise SystemExit(f"FAIL: Saved ticket missing from {resource}")

    auth = login()
    options = call(REPORTS + "/options")
    check(options["areas"] and options["categories"], "Missing reporting options")
    sample = {"areaId": options["areas"][0]["id"], "originalDescription": "二楼东区窗边的灯一直闪烁。",
              "locationText": "二楼东区窗边"}
    if args.verify_only:
        ticket_id = str(UUID(SAVED.read_text().strip()))
    else:
        form = dict(sample, categoryId=options["categories"][0]["id"], title="演示报修：灯管闪烁",
                    description=sample["originalDescription"])
        call(TICKETS, "POST", form, 403)
        created = call(TICKETS, "POST", form, 201, auth)
        ticket_id = str(UUID(created["id"]))
        check(created["status"] == "UNCLAIMED" and created["priority"] == "NORMAL", "Unexpected initial state")
        call(f"{TICKETS}/{ticket_id}/comments", "POST", {"content": COMMENT}, 201, auth)
        for method in ("PUT", "DELETE", "PUT"):
            call(f"{TICKETS}/{ticket_id}/follow", method, expected=204, headers=auth)
            summary = call(f"{SUMMARIES}/{ticket_id}")
            check(summary["following"] == (method == "PUT"), "Follow state did not change")
        logout()
        auth = login()
        print("PASS: login, options, CSRF rejection, submission, comment, follow, unfollow and re-login")

    detail = call(f"{TICKETS}/{ticket_id}")
    check(detail["id"] == ticket_id and detail["originalDescription"] == detail["description"]
          == sample["originalDescription"], "Unexpected ticket detail")
    check(any(c["ticketId"] == ticket_id and c["authorId"] == detail["reporterId"] and c["content"] == COMMENT
              for c in items(f"{TICKETS}/{ticket_id}/comments")), "Missing saved comment")
    check(find_ticket(TICKETS + "/mine")["status"] == "UNCLAIMED", "Comment changed the ticket status")
    summary = find_ticket(SUMMARIES, following="true")
    fields = {"id", "areaId", "areaName", "categoryId", "categoryName", "status", "priority",
              "createdAt", "updatedAt", "following", "title", "description", "locationText"}
    check(summary["following"] is True and fields == summary.keys(),
          "Unexpected fields in followed summary")
    print("PASS: saved ticket, comment, status and limited follow summary")
    if not args.verify_only:
        DEMO.mkdir(mode=0o700, exist_ok=True)
        SAVED.write_text(ticket_id + "\n")

    if args.manual or args.live:
        result = call(REPORTS + "/assistance", "POST", sample, headers=auth)
        if args.manual:
            check(result["available"] is False and result["draft"] is None and result["matches"] == [],
                  "Expected unavailable assistance")
            print("PASS: assistance unavailable, manual reporting works")
        else:
            check(result["available"] is True and (result["draft"] or {}).get("title", "").strip(),
                  "No usable draft")
            check(result["matchingAvailable"] is True and isinstance(result["matches"], list),
                  "Duplicate check unavailable")
            print("PASS: draft and duplicate check available")
    logout()


if __name__ == "__main__":
    os.umask(0o077)
    main()
