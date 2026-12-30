# -*- coding: utf-8 -*-
"""独立运行态探针；通过 PROBE_ID / PROBE_DB / PROBE_BASE 隔离各轮测试。"""
import concurrent.futures
import json
import os
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = os.environ.get("PROBE_BASE", "http://localhost:19096")
DB = os.environ.get("PROBE_DB", "xm-blog-t11")
PROBE_ID = os.environ.get("PROBE_ID", "t11")
FAIL_FAST = os.environ.get("PROBE_FAIL_FAST") == "1"
TS = str(int(time.time()))
PREFIX = PROBE_ID + "r_" + TS
OUT = os.path.join(os.path.dirname(__file__), PROBE_ID + "-runtime-probe.json")
results = []
failed = False
created_users = []
created_activities = []
created_blogs = []


def call(method, path, token=None, body=None, headers=None):
    hdrs = dict(headers or {})
    data = None
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        hdrs["Content-Type"] = "application/json"
    if token:
        hdrs["token"] = token
    req = urllib.request.Request(BASE + path, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(req, timeout=25) as resp:
            raw = resp.read().decode("utf-8", "replace")
            status = resp.status
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", "replace")
        status = exc.code
    except Exception as exc:
        return {"http": None, "code": None, "error": repr(exc), "data": None, "raw": ""}
    try:
        js = json.loads(raw)
    except Exception:
        js = {}
    return {"http": status, "code": js.get("code"), "msg": js.get("msg"), "data": js.get("data"), "raw": raw[:500]}


def sql(query):
    env = dict(os.environ)
    env["MYSQL_PWD"] = "123456"
    proc = subprocess.run(["mysql", "-uroot", "-N", "-B", DB, "-e", query], env=env,
                          capture_output=True, text=True, encoding="utf-8", errors="replace")
    if proc.returncode:
        raise RuntimeError(proc.stderr.strip())
    return proc.stdout.strip()


def scalar(query):
    value = sql(query)
    return value.splitlines()[0] if value else ""


def record(name, passed, evidence):
    global failed
    item = {"name": name, "passed": bool(passed), "evidence": evidence}
    results.append(item)
    print(("PASS" if passed else "FAIL") + " " + name + " " + json.dumps(evidence, ensure_ascii=False), flush=True)
    if not passed and FAIL_FAST:
        failed = True
        with open(OUT, "w", encoding="utf-8") as fh:
            json.dump({"prefix": PREFIX, "total": len(results), "pass": sum(r["passed"] for r in results),
                       "fail": 1, "failed_fast": True, "results": results}, fh, ensure_ascii=False, indent=2)
        raise RuntimeError("PROBE_FAIL_FAST: " + name)


def login(username, password, role="USER", xff=None):
    headers = {"X-Forwarded-For": xff} if xff else None
    return call("POST", "/login", body={"username": username, "password": password, "role": role}, headers=headers)


def make_user(label, password="pass123"):
    username = PREFIX + "_" + label
    call("POST", "/register", body={"username": username, "password": password, "name": label, "role": "USER"})
    lr = login(username, password)
    data = lr.get("data") or {}
    uid = data.get("id")
    if uid:
        created_users.append(uid)
    return uid, data.get("token"), username


def make_activity(admin_token, label, max_count):
    name = PREFIX + "_" + label
    response = call("POST", "/activity/add", admin_token, {"name": name, "descr": "t11", "start": "2026-01-01", "end": "2099-01-01", "form": "线上", "address": "test", "host": "test", "content": "<p>t11</p>", "maxCount": max_count})
    if response.get("code") != "200":
        raise RuntimeError("活动夹具创建失败: " + str(response))
    aid = int(scalar("SELECT id FROM activity WHERE name='%s'" % name))
    created_activities.append(aid)
    return aid


def make_blog(token, label, content="<p>t11</p>"):
    title = PREFIX + "_" + label
    response = call("POST", "/blog/add", token, {"title": title, "content": content})
    if response.get("code") != "200":
        raise RuntimeError("博客夹具创建失败: " + str(response))
    bid = int(scalar("SELECT id FROM blog WHERE title='%s'" % title))
    created_blogs.append(bid)
    return bid


def activity_state(aid):
    return {"sign_rows": int(scalar("SELECT COUNT(*) FROM activity_sign WHERE activity_id=%d" % aid)),
            "sign_count": int(scalar("SELECT sign_count FROM activity WHERE id=%d" % aid))}


def delete_activity(admin_token, aid):
    call("DELETE", "/activity/delete/%d" % aid, admin_token)
    if aid in created_activities:
        created_activities.remove(aid)


def delete_blog(admin_token, bid):
    call("DELETE", "/blog/delete/%d" % bid, admin_token)
    if bid in created_blogs:
        created_blogs.remove(bid)


def delete_user(admin_token, uid):
    call("DELETE", "/user/delete/%d" % uid, admin_token)
    if uid in created_users:
        created_users.remove(uid)


def main():
    admin_token = (login("admin", "admin", "ADMIN").get("data") or {}).get("token")
    if not admin_token:
        raise RuntimeError("管理员登录失败")

    aid = make_activity(admin_token, "race32", 1)
    users = [make_user("race%02d" % i) for i in range(32)]
    with concurrent.futures.ThreadPoolExecutor(max_workers=32) as pool:
        responses = list(pool.map(lambda u: call("POST", "/activitySign/add", u[1], {"activityId": aid}), users))
    state = activity_state(aid)
    success = sum(r.get("code") == "200" for r in responses)
    record("R-104 32并发报名名额=1", success == 1 and state == {"sign_rows": 1, "sign_count": 1},
           {"success": success, "state": state, "codes": {str(c): sum(r.get("code") == c for r in responses) for c in set(r.get("code") for r in responses)}})
    delete_activity(admin_token, aid)
    for uid, _, _ in users:
        delete_user(admin_token, uid)

    aid = make_activity(admin_token, "cancelrace", 0)
    uid, tok, _ = make_user("cancel")
    call("POST", "/activitySign/add", tok, {"activityId": aid})
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
        responses = list(pool.map(lambda _: call("DELETE", "/activitySign/deleteByActivity?activityId=%d" % aid, tok), range(12)))
    state = activity_state(aid)
    record("R-104 并发取消幂等", state == {"sign_rows": 0, "sign_count": 0}, {"state": state, "success": sum(r.get("code") == "200" for r in responses)})
    delete_activity(admin_token, aid)
    delete_user(admin_token, uid)

    aid = make_activity(admin_token, "admindel", 0)
    uid, tok, _ = make_user("admindel")
    call("POST", "/activitySign/add", tok, {"activityId": aid})
    sid = int(scalar("SELECT id FROM activity_sign WHERE activity_id=%d AND user_id=%d" % (aid, uid)))
    call("DELETE", "/activitySign/delete/%d" % sid, admin_token)
    state = activity_state(aid)
    record("R-104 管理员删报名回补", state == {"sign_rows": 0, "sign_count": 0}, {"state": state})
    delete_activity(admin_token, aid)
    delete_user(admin_token, uid)

    aid = make_activity(admin_token, "systemowner", 0)
    owner = scalar("SELECT COALESCE(user_id,'NULL') FROM activity WHERE id=%d" % aid)
    uid, tok, _ = make_user("systemreporter")
    call("POST", "/report/add", tok, {"fid": aid, "module": "活动", "reason": "t11 system owner"})
    rid = int(scalar("SELECT id FROM report WHERE fid=%d AND module='活动' AND user_id=%d" % (aid, uid)))
    handle = call("POST", "/report/handle?id=%d&action=BAN" % rid, admin_token)
    user1_status = scalar("SELECT status FROM user WHERE id=1")
    record("R-105 系统活动BAN拒绝且不错封", owner == "NULL" and handle.get("code") == "400" and user1_status == "0",
           {"activity_user_id": owner, "handle_code": handle.get("code"), "user1_status": user1_status})
    delete_user(admin_token, uid)
    delete_activity(admin_token, aid)

    author, author_tok, _ = make_user("deleteauthor")
    reporter, reporter_tok, _ = make_user("deletereporter")
    bid = make_blog(author_tok, "reportdelete")
    call("POST", "/report/add", reporter_tok, {"fid": bid, "module": "博客", "reason": "t11 delete"})
    rid = int(scalar("SELECT id FROM report WHERE fid=%d AND module='博客' AND user_id=%d" % (bid, reporter)))
    call("POST", "/report/handle?id=%d&action=DELETE" % rid, admin_token)
    my = call("GET", "/report/myReports", reporter_tok)
    rows = (my.get("data") or {}).get("list") or []
    remaining = int(scalar("SELECT COUNT(*) FROM report WHERE id=%d" % rid))
    record("R-111 DELETE后处理结果保留", remaining == 1 and any(r.get("id") == rid and r.get("handleResult") == "DELETE" for r in rows),
           {"report_rows": remaining, "myReports": [{"id": r.get("id"), "result": r.get("handleResult")} for r in rows]})
    if bid in created_blogs:
        created_blogs.remove(bid)
    delete_user(admin_token, author)
    delete_user(admin_token, reporter)

    aid = make_activity(admin_token, "usercascade", 0)
    target, target_tok, _ = make_user("cascadetarget")
    actor, actor_tok, _ = make_user("cascadeactor")
    call("POST", "/activitySign/add", target_tok, {"activityId": aid})
    bid = make_blog(actor_tok, "cascadeblog")
    call("POST", "/comment/add", target_tok, {"fid": bid, "module": "博客", "content": "target comment"})
    cid = int(scalar("SELECT id FROM comment WHERE fid=%d AND module='博客' AND user_id=%d" % (bid, target)))
    call("POST", "/comment/add", actor_tok, {"fid": bid, "module": "博客", "content": "actor reply", "pid": cid, "rootId": cid})
    call("POST", "/report/add", target_tok, {"fid": aid, "module": "活动", "reason": "t11 cascade"})
    delete_user(admin_token, target)
    orphan_notifications = int(scalar("SELECT COUNT(*) FROM notification WHERE user_id=%d" % target))
    orphan_reports = int(scalar("SELECT COUNT(*) FROM report WHERE user_id=%d" % target))
    state = activity_state(aid)
    record("R-109/R-104 用户级联与计数", orphan_notifications == 0 and orphan_reports == 0 and state == {"sign_rows": 0, "sign_count": 0},
           {"orphan_notifications": orphan_notifications, "orphan_reports": orphan_reports, "activity": state})
    delete_activity(admin_token, aid)
    delete_blog(admin_token, bid)
    delete_user(admin_token, actor)

    uid, _, username = make_user("xff")
    failures = [login(username, "wrong", xff="198.51.100.10") for _ in range(5)]
    locked = login(username, "pass123", xff="198.51.100.10")
    spoofed = login(username, "pass123", xff="198.51.100.11")
    record("R-112 非可信XFF不得绕过", locked.get("code") == "429" and spoofed.get("code") == "429",
           {"locked_same_ip": locked.get("code"), "spoofed_new_xff": spoofed.get("code"), "wrong_codes": [r.get("code") for r in failures]})
    delete_user(admin_token, uid)

    author, author_tok, _ = make_user("notifyauthor")
    commenter, commenter_tok, _ = make_user("notifycommenter")
    bid = make_blog(author_tok, "notifyfault")
    sql("CREATE TRIGGER t11_fail_notification BEFORE INSERT ON notification FOR EACH ROW SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='t11 injected notification failure'")
    try:
        response = call("POST", "/comment/add", commenter_tok, {"fid": bid, "module": "博客", "content": "notification fault must not rollback"})
    finally:
        sql("DROP TRIGGER IF EXISTS t11_fail_notification")
    comment_rows = int(scalar("SELECT COUNT(*) FROM comment WHERE fid=%d AND module='博客' AND user_id=%d" % (bid, commenter)))
    record("R-103 通知故障不回滚评论", response.get("code") == "200" and comment_rows == 1, {"code": response.get("code"), "comment_rows": comment_rows})
    delete_blog(admin_token, bid)
    delete_user(admin_token, author)
    delete_user(admin_token, commenter)

    # 双表同号：ADMIN.id=N 处理 USER.id=N 的举报，回执不得被当成自通知跳过。
    author, author_tok, _ = make_user("sameidauthor")
    same_user, same_tok, _ = make_user("sameiduser")
    other, other_tok, _ = make_user("otherrecipient")
    bid = make_blog(author_tok, "sameidreport")
    same_admin_name = PREFIX + "_sameadmin"
    call("POST", "/admin/add", admin_token, {"username": same_admin_name, "password": "adminpass123", "name": "同号管理员"})
    sql("UPDATE admin SET id=%d WHERE username='%s'" % (same_user, same_admin_name))
    same_admin_token = (login(same_admin_name, "adminpass123", "ADMIN").get("data") or {}).get("token")
    call("POST", "/report/add", same_tok, {"fid": bid, "module": "博客", "reason": "same id receipt"})
    same_rid = int(scalar("SELECT id FROM report WHERE fid=%d AND user_id=%d" % (bid, same_user)))
    call("POST", "/report/add", other_tok, {"fid": bid, "module": "博客", "reason": "other recipient"})
    other_rid = int(scalar("SELECT id FROM report WHERE fid=%d AND user_id=%d" % (bid, other)))
    ignore_handle = call("POST", "/report/handle?id=%d&action=IGNORE" % same_rid, same_admin_token)
    same_receipts = int(scalar("SELECT COUNT(*) FROM notification WHERE user_id=%d AND module='博客' AND fid=%d AND type='SYSTEM'" % (same_user, bid)))
    ignore_actor = scalar("SELECT COALESCE(MAX(actor_id),'NULL') FROM notification WHERE user_id=%d AND fid=%d AND type='SYSTEM'" % (same_user, bid))
    record("R-111 同号IGNORE回执", ignore_handle.get("code") == "200" and same_receipts == 1 and ignore_actor == "NULL",
           {"shared_id": same_user, "handle_code": ignore_handle.get("code"), "system_receipts": same_receipts, "actor_id": ignore_actor})

    delete_bid = make_blog(author_tok, "sameiddelete")
    call("POST", "/report/add", same_tok, {"fid": delete_bid, "module": "博客", "reason": "same id delete receipt"})
    delete_rid = int(scalar("SELECT id FROM report WHERE fid=%d AND user_id=%d" % (delete_bid, same_user)))
    delete_handle = call("POST", "/report/handle?id=%d&action=DELETE" % delete_rid, same_admin_token)
    delete_receipts = int(scalar("SELECT COUNT(*) FROM notification WHERE user_id=%d AND fid=%d AND type='SYSTEM'" % (same_user, delete_bid)))
    record("R-111 同号DELETE回执", delete_handle.get("code") == "200" and delete_receipts == 1,
           {"handle_code": delete_handle.get("code"), "system_receipts": delete_receipts, "fid": delete_bid})
    if delete_bid in created_blogs:
        created_blogs.remove(delete_bid)

    ban_bid = make_blog(author_tok, "sameidban")
    call("POST", "/report/add", same_tok, {"fid": ban_bid, "module": "博客", "reason": "same id ban receipt"})
    ban_rid = int(scalar("SELECT id FROM report WHERE fid=%d AND user_id=%d" % (ban_bid, same_user)))
    ban_handle = call("POST", "/report/handle?id=%d&action=BAN" % ban_rid, same_admin_token)
    ban_receipts = int(scalar("SELECT COUNT(*) FROM notification WHERE user_id=%d AND fid=%d AND type='SYSTEM'" % (same_user, ban_bid)))
    banned_status = scalar("SELECT status FROM user WHERE id=%d" % author)
    call("PUT", "/user/unban/%d" % author, admin_token)
    record("R-111 同号BAN回执", ban_handle.get("code") == "200" and ban_receipts == 1 and banned_status == "1",
           {"handle_code": ban_handle.get("code"), "system_receipts": ban_receipts, "author_status_before_unban": banned_status})

    call("POST", "/report/handle?id=%d&action=IGNORE" % other_rid, same_admin_token)
    before = int(scalar("SELECT COUNT(*) FROM notification WHERE user_id=%d AND fid=%d AND type='SYSTEM'" % (other, bid)))
    system_actor = scalar("SELECT COALESCE(MAX(actor_id),'NULL') FROM notification WHERE user_id=%d AND fid=%d AND type='SYSTEM'" % (other, bid))
    other_bid = make_blog(other_tok, "usernotifycleanup")
    call("POST", "/comment/add", same_tok, {"fid": other_bid, "module": "博客", "content": "same user comment notification"})
    user_before = int(scalar("SELECT COUNT(*) FROM notification WHERE user_id=%d AND actor_id=%d AND fid=%d AND type='COMMENT'" % (other, same_user, other_bid)))
    delete_user(admin_token, same_user)
    after = int(scalar("SELECT COUNT(*) FROM notification WHERE user_id=%d AND fid=%d AND type='SYSTEM'" % (other, bid)))
    user_after = int(scalar("SELECT COUNT(*) FROM notification WHERE user_id=%d AND actor_id=%d AND fid=%d AND type='COMMENT'" % (other, same_user, other_bid)))
    record("R-109 删用户不得误删管理员给他人通知", before == 1 and after == 1 and system_actor == "NULL",
           {"before": before, "after": after, "system_actor_id": system_actor, "recipient": other})
    record("R-109 USER触发通知仍清理", user_before == 1 and user_after == 0,
           {"before": user_before, "after": user_after, "actor_id": same_user, "recipient": other})
    sql("DELETE FROM admin WHERE username='%s'" % same_admin_name)
    delete_blog(admin_token, bid)
    delete_user(admin_token, author)
    delete_user(admin_token, other)

    detail = call("GET", "/activity/selectById/1")
    data = detail.get("data") or {}
    values = [data.get(k) for k in ("isLike", "isCollect", "likesCount", "collectCount")]
    record("R-106 匿名活动四字段", detail.get("code") == "200" and values == [False, False, 1, 0], {"values": values})
    keyword = urllib.parse.quote("基本用法")
    search = call("GET", "/blog/selectPage?pageNum=1&pageSize=10&title=" + keyword)
    blogs = (search.get("data") or {}).get("list") or []
    record("R-113 正文命中搜索", any(b.get("id") == 1 for b in blogs), {"ids": [b.get("id") for b in blogs], "code": search.get("code")})


if __name__ == "__main__":
    admin_token = None
    try:
        admin_token = (login("admin", "admin", "ADMIN").get("data") or {}).get("token")
        main()
    finally:
        sql("DROP TRIGGER IF EXISTS t11_fail_notification")
        if admin_token and not failed:
            for aid in list(created_activities):
                delete_activity(admin_token, aid)
            for bid in list(created_blogs):
                delete_blog(admin_token, bid)
            for uid in list(created_users):
                delete_user(admin_token, uid)
        with open(OUT, "w", encoding="utf-8") as fh:
            json.dump({"prefix": PREFIX, "total": len(results), "pass": sum(r["passed"] for r in results),
                       "fail": sum(not r["passed"] for r in results), "results": results}, fh, ensure_ascii=False, indent=2)
        print("SUMMARY", len(results), sum(r["passed"] for r in results), sum(not r["passed"] for r in results), flush=True)
