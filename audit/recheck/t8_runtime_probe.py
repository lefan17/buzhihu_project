# -*- coding: utf-8 -*-
"""t8 独立复核运行态探针：只调用 API 与查询/清理本探针创建的测试数据。"""
import concurrent.futures
import json
import os
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request

BASE = "http://localhost:9091"
TS = str(int(time.time()))
PREFIX = "t8r_" + TS
OUT = os.path.join(os.path.dirname(__file__), "t8-runtime-probe.json")
results = []
created_users = []
all_user_ids = []
created_activities = []
created_blogs = []


def call(method, path, token=None, body=None, headers=None):
    hdrs = dict(headers or {})
    data = None
    if body is not None:
        data = json.dumps(body).encode()
        hdrs["Content-Type"] = "application/json"
    if token:
        hdrs["token"] = token
    req = urllib.request.Request(BASE + path, data=data, headers=hdrs, method=method)
    try:
        with urllib.request.urlopen(req, timeout=20) as resp:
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
    cmd = ["mysql", "-uroot", "-N", "-B", "xm-blog", "-e", query]
    proc = subprocess.run(cmd, env=env, capture_output=True, text=True, encoding="utf-8", errors="replace")
    if proc.returncode:
        raise RuntimeError(proc.stderr.strip())
    return proc.stdout.strip()


def scalar(query):
    value = sql(query)
    return value.splitlines()[0] if value else ""


def record(name, passed, evidence):
    item = {"name": name, "passed": bool(passed), "evidence": evidence}
    results.append(item)
    print(("PASS" if passed else "FAIL") + " " + name + " " + json.dumps(evidence, ensure_ascii=False))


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
        all_user_ids.append(uid)
    return uid, data.get("token"), username


def make_activity(admin_token, label, max_count):
    name = PREFIX + "_" + label
    call("POST", "/activity/add", admin_token, {"name": name, "descr": "t8", "start": "2026-01-01", "end": "2099-01-01", "form": "线上", "address": "test", "host": "test", "content": "<p>t8</p>", "maxCount": max_count})
    aid = int(scalar("SELECT id FROM activity WHERE name='%s'" % name))
    created_activities.append(aid)
    return aid


def activity_state(aid):
    return {"sign_rows": int(scalar("SELECT COUNT(*) FROM activity_sign WHERE activity_id=%d" % aid)), "sign_count": int(scalar("SELECT sign_count FROM activity WHERE id=%d" % aid))}


def delete_activity(admin_token, aid):
    call("DELETE", "/activity/delete/%d" % aid, admin_token)
    if aid in created_activities:
        created_activities.remove(aid)


def delete_user(admin_token, uid):
    call("DELETE", "/user/delete/%d" % uid, admin_token)
    if uid in created_users:
        created_users.remove(uid)


def main():
    admin_login = login("admin", "admin", "ADMIN")
    admin_token = (admin_login.get("data") or {}).get("token")
    if not admin_token:
        raise RuntimeError("管理员登录失败: " + str(admin_login))

    # R-B2：所有受保护字段均不得被普通用户修改。
    uid, tok, username = make_user("profile")
    before = sql("SELECT CONCAT(role,'|',status,'|',username,'|',create_time) FROM user WHERE id=%d" % uid)
    call("PUT", "/user/update", tok, {"id": uid, "role": "ADMIN", "status": "1", "password": "hacked", "username": "hacked", "createTime": "hacked", "name": "合法改名"})
    row = sql("SELECT CONCAT(role,'|',status,'|',username,'|',create_time) FROM user WHERE id=%d" % uid)
    old_login = login(username, "pass123")
    new_login = login(username, "hacked")
    record("R-B2 全字段防批量赋值", row == before and old_login.get("code") == "200" and new_login.get("code") != "200", {"before": before, "after": row, "old_password_code": old_login.get("code"), "new_password_code": new_login.get("code")})
    delete_user(admin_token, uid)

    # R-102：body.role=ADMIN 不得切换到管理员表。
    uid, tok, username = make_user("password")
    new_password = "newpass" + "123"
    body = {"password": "pass123", "newPassword": new_password, "role": "ADMIN", "username": "admin"}
    pw = call("PUT", "/updatePassword", tok, body)
    admin_after = login("admin", "admin", "ADMIN")
    user_new = login(username, "newpass123")
    record("R-102 改密角色取 token", pw.get("code") == "200" and admin_after.get("code") == "200" and user_new.get("code") == "200", {"update_code": pw.get("code"), "admin_old_password_code": admin_after.get("code"), "user_new_password_code": user_new.get("code")})
    delete_user(admin_token, uid)

    # R-104：32 个不同用户并发抢 1 个名额。
    aid = make_activity(admin_token, "race32", 1)
    users = [make_user("race%02d" % i) for i in range(32)]
    with concurrent.futures.ThreadPoolExecutor(max_workers=32) as pool:
        responses = list(pool.map(lambda u: call("POST", "/activitySign/add", u[1], {"activityId": aid}), users))
    state = activity_state(aid)
    success = sum(r.get("code") == "200" for r in responses)
    record("R-104 32并发报名名额=1", success == 1 and state == {"sign_rows": 1, "sign_count": 1}, {"success": success, "state": state, "codes": {str(c): sum(r.get("code") == c for r in responses) for c in set(r.get("code") for r in responses)}})
    delete_activity(admin_token, aid)
    for uid, _, _ in users:
        delete_user(admin_token, uid)

    # R-104：同一报名并发取消不得重复递减。
    aid = make_activity(admin_token, "cancelrace", 0)
    uid, tok, _ = make_user("cancel")
    call("POST", "/activitySign/add", tok, {"activityId": aid})
    sid = int(scalar("SELECT id FROM activity_sign WHERE activity_id=%d AND user_id=%d" % (aid, uid)))
    with concurrent.futures.ThreadPoolExecutor(max_workers=12) as pool:
        responses = list(pool.map(lambda _: call("DELETE", "/activitySign/deleteByActivity?activityId=%d" % aid, tok), range(12)))
    state = activity_state(aid)
    record("R-104 并发取消幂等", state == {"sign_rows": 0, "sign_count": 0}, {"state": state, "success": sum(r.get("code") == "200" for r in responses)})
    delete_activity(admin_token, aid)
    delete_user(admin_token, uid)

    # R-104：管理员删除报名也必须回补计数。
    aid = make_activity(admin_token, "admindel", 0)
    uid, tok, _ = make_user("admindel")
    call("POST", "/activitySign/add", tok, {"activityId": aid})
    sid = int(scalar("SELECT id FROM activity_sign WHERE activity_id=%d AND user_id=%d" % (aid, uid)))
    call("DELETE", "/activitySign/delete/%d" % sid, admin_token)
    state = activity_state(aid)
    record("R-104 管理员删报名回补计数", state == {"sign_rows": 0, "sign_count": 0}, {"state": state})
    delete_activity(admin_token, aid)
    delete_user(admin_token, uid)

    # R-105：ADMIN 创建活动的数值 id 不得被当作用户 id 封禁。
    aid = make_activity(admin_token, "ownerban", 0)
    owner_id = int(scalar("SELECT user_id FROM activity WHERE id=%d" % aid))
    uid, tok, _ = make_user("reporterban")
    call("POST", "/report/add", tok, {"fid": aid, "module": "活动", "reason": "t8 owner"})
    rid = int(scalar("SELECT id FROM report WHERE fid=%d AND module='活动' AND user_id=%d" % (aid, uid)))
    handle = call("POST", "/report/handle?id=%d&action=BAN" % rid, admin_token)
    user_status = scalar("SELECT status FROM user WHERE id=%d" % owner_id)
    admin_still = login("admin", "admin", "ADMIN")
    record("R-105 活动 BAN 不错封同号 USER", not (owner_id == 1 and user_status == "1" and admin_still.get("code") == "200"), {"activity_user_id": owner_id, "same_id_user_status": user_status, "handle_code": handle.get("code"), "admin_login_code": admin_still.get("code")})
    call("PUT", "/user/unban/%d" % owner_id, admin_token)
    delete_activity(admin_token, aid)
    delete_user(admin_token, uid)

    # R-111：DELETE 处理后举报人仍须能查到处理结果。
    author, author_tok, _ = make_user("blogauthor")
    reporter, reporter_tok, _ = make_user("blogreporter")
    title = PREFIX + "_reportdelete"
    call("POST", "/blog/add", author_tok, {"title": title, "content": "<p>t8 report</p>"})
    bid = int(scalar("SELECT id FROM blog WHERE title='%s'" % title))
    created_blogs.append(bid)
    call("POST", "/report/add", reporter_tok, {"fid": bid, "module": "博客", "reason": "t8 delete"})
    rid = int(scalar("SELECT id FROM report WHERE fid=%d AND module='博客' AND user_id=%d" % (bid, reporter)))
    call("POST", "/report/handle?id=%d&action=DELETE" % rid, admin_token)
    my = call("GET", "/report/myReports", reporter_tok)
    rows = (my.get("data") or {}).get("list") or []
    remaining = int(scalar("SELECT COUNT(*) FROM report WHERE id=%d" % rid))
    record("R-111 DELETE 后举报结果可查", remaining == 1 and any(r.get("id") == rid and r.get("handleResult") == "DELETE" for r in rows), {"report_rows": remaining, "myReports_ids": [r.get("id") for r in rows], "my_code": my.get("code")})
    if bid in created_blogs:
        created_blogs.remove(bid)
    delete_user(admin_token, author)
    delete_user(admin_token, reporter)

    # R-109/R-104：删用户须清通知/举报且回补报名计数。
    aid = make_activity(admin_token, "usercascade", 0)
    target, target_tok, _ = make_user("cascadetarget")
    actor, actor_tok, _ = make_user("cascadeactor")
    call("POST", "/activitySign/add", target_tok, {"activityId": aid})
    title = PREFIX + "_cascadeblog"
    call("POST", "/blog/add", actor_tok, {"title": title, "content": "<p>t8 cascade</p>"})
    bid = int(scalar("SELECT id FROM blog WHERE title='%s'" % title))
    created_blogs.append(bid)
    call("POST", "/comment/add", target_tok, {"fid": bid, "module": "博客", "content": "target comment"})
    cid = int(scalar("SELECT id FROM comment WHERE fid=%d AND module='博客' AND user_id=%d" % (bid, target)))
    call("POST", "/comment/add", actor_tok, {"fid": bid, "module": "博客", "content": "actor reply", "pid": cid, "rootId": cid})
    call("POST", "/report/add", target_tok, {"fid": aid, "module": "活动", "reason": "t8 cascade"})
    delete_user(admin_token, target)
    orphan_notifications = int(scalar("SELECT COUNT(*) FROM notification WHERE user_id=%d" % target))
    orphan_reports = int(scalar("SELECT COUNT(*) FROM report WHERE user_id=%d" % target))
    state = activity_state(aid)
    record("R-109/R-104 用户级联完整", orphan_notifications == 0 and orphan_reports == 0 and state == {"sign_rows": 0, "sign_count": 0}, {"orphan_notifications": orphan_notifications, "orphan_reports": orphan_reports, "activity": state})
    sql("DELETE FROM notification WHERE user_id=%d OR actor_id=%d" % (target, target))
    sql("DELETE FROM report WHERE user_id=%d" % target)
    delete_activity(admin_token, aid)
    call("DELETE", "/blog/delete/%d" % bid, admin_token)
    if bid in created_blogs:
        created_blogs.remove(bid)
    delete_user(admin_token, actor)

    # R-112：直连客户端可伪造 XFF 换“IP”绕过账号+IP 锁。
    uid, _, username = make_user("xff")
    ip1 = "198.51.100.10"
    failures = [login(username, "wrong", xff=ip1) for _ in range(5)]
    locked = login(username, "pass123", xff=ip1)
    spoofed = login(username, "pass123", xff="198.51.100.11")
    record("R-112 非可信 XFF 不得绕过锁定", spoofed.get("code") != "200", {"locked_same_ip": locked.get("code"), "spoofed_new_xff": spoofed.get("code"), "wrong_codes": [r.get("code") for r in failures]})
    delete_user(admin_token, uid)

    # R-106/R-113：活动四字段及正文搜索。
    detail = call("GET", "/activity/selectById/1")
    data = detail.get("data") or {}
    keys = [data.get(k) for k in ("isLike", "isCollect", "likesCount", "collectCount")]
    record("R-106 匿名活动四字段", detail.get("code") == "200" and keys == [False, False, 1, 0], {"values": keys})
    keyword = urllib.parse.quote("基本用法")
    search = call("GET", "/blog/selectPage?pageNum=1&pageSize=10&title=" + keyword)
    blogs = (search.get("data") or {}).get("list") or []
    record("R-113 正文命中搜索", any(b.get("id") == 1 for b in blogs), {"ids": [b.get("id") for b in blogs], "code": search.get("code")})

    return 0


if __name__ == "__main__":
    admin_token = None
    try:
        # 保存 admin token 供异常清理；main 内部也会登录。
        admin_token = (login("admin", "admin", "ADMIN").get("data") or {}).get("token")
        code = main()
    finally:
        if admin_token:
            for aid in list(created_activities):
                call("DELETE", "/activity/delete/%d" % aid, admin_token)
            for bid in list(created_blogs):
                call("DELETE", "/blog/delete/%d" % bid, admin_token)
            for uid in list(created_users):
                call("DELETE", "/user/delete/%d" % uid, admin_token)
        # 清理本批测试用户的通知/举报残留，不影响种子或其他测试数据。
        if all_user_ids:
            ids = ",".join(str(uid) for uid in all_user_ids)
            sql("DELETE FROM notification WHERE user_id IN (%s) OR actor_id IN (%s)" % (ids, ids))
            sql("DELETE FROM report WHERE user_id IN (%s)" % ids)
        with open(OUT, "w", encoding="utf-8") as fh:
            json.dump({"prefix": PREFIX, "total": len(results), "pass": sum(r["passed"] for r in results), "fail": sum(not r["passed"] for r in results), "results": results}, fh, ensure_ascii=False, indent=2)
        print("SUMMARY", len(results), sum(r["passed"] for r in results), sum(not r["passed"] for r in results))
