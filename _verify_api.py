# -*- coding: utf-8 -*-
"""整改后运行态验证脚本（只读式调用 HTTP，不做业务代码修改）。
覆盖：登录、publicInfo 泄露、USER 自改 role、旧默认密钥自签 ADMIN、普通用户删他人资源、混合归属批量删除。
输出：逐项 PASS/FAIL + 响应原文摘要，写入 _verify_results.json 供报告引用。
"""
import json, os, sys, time, hmac, hashlib, base64
import urllib.request, urllib.error

BASE = "http://localhost:9091"
RESULTS = []

def b64url(b):
    return base64.urlsafe_b64encode(b).rstrip(b"=")

def forge_jwt(audience, secret):
    header = {"alg": "HS256", "typ": "JWT"}
    payload = {"aud": [audience], "exp": int(time.time()) + 7200}
    h = b64url(json.dumps(header, separators=(",", ":")).encode())
    p = b64url(json.dumps(payload, separators=(",", ":")).encode())
    signing_input = h + b"." + p
    sig = hmac.new(secret.encode(), signing_input, hashlib.sha256).digest()
    return (signing_input + b"." + b64url(sig)).decode()

def call(method, path, token=None, body=None, raw=False):
    url = BASE + path
    data = None
    headers = {}
    if body is not None:
        data = json.dumps(body).encode()
        headers["Content-Type"] = "application/json"
    if token:
        headers["token"] = token
    req = urllib.request.Request(url, data=data, headers=headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=15) as resp:
            status = resp.status
            txt = resp.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        status = e.code
        txt = e.read().decode("utf-8", "replace")
    except Exception as e:
        return {"_error": repr(e), "_http": None, "_raw": ""}
    try:
        js = json.loads(txt)
    except Exception:
        js = None
    return {"_http": status, "_json": js, "_raw": txt}

def rec(name, req_desc, resp, verdict, reason, extra=None):
    item = {
        "name": name,
        "request": req_desc,
        "http": resp.get("_http"),
        "code": (resp.get("_json") or {}).get("code") if resp.get("_json") else None,
        "msg": (resp.get("_json") or {}).get("msg") if resp.get("_json") else None,
        "raw_head": (resp.get("_raw") or "")[:600],
        "verdict": verdict,
        "reason": reason,
    }
    if extra:
        item.update(extra)
    RESULTS.append(item)
    print("=" * 70)
    print("[%s] %s" % (verdict, name))
    print("  req:", req_desc)
    print("  http=%s code=%s msg=%s" % (item["http"], item["code"], item["msg"]))
    print("  raw:", item["raw_head"][:300])
    print("  reason:", reason)

def main():
    ts = str(int(time.time()))
    ok = True

    # ---------- 1. 登录：管理员 ----------
    r = call("POST", "/login", body={"username": "admin", "password": "admin", "role": "ADMIN"})
    admin_tok = ((r.get("_json") or {}).get("data") or {}).get("token") if r.get("_json") else None
    pass1 = r.get("_http") == 200 and r.get("_json") and r["_json"].get("code") == "200" and bool(admin_tok)
    rec("1.登录-管理员 admin/admin", "POST /login {admin/admin/ADMIN}", r,
        "PASS" if pass1 else "FAIL", "期望 code=200 且返回 token；实际 token=%s" % (bool(admin_tok)))

    # ---------- 2. 登录：普通用户 ----------
    r = call("POST", "/login", body={"username": "zhangsan", "password": "123456", "role": "USER"})
    user_tok = ((r.get("_json") or {}).get("data") or {}).get("token") if r.get("_json") else None
    user_id = ((r.get("_json") or {}).get("data") or {}).get("id") if r.get("_json") else None
    pass2 = r.get("_http") == 200 and r.get("_json") and r["_json"].get("code") == "200" and bool(user_tok)
    rec("2.登录-普通用户 zhangsan/123456", "POST /login {zhangsan/123456/USER}", r,
        "PASS" if pass2 else "FAIL", "期望 code=200 且返回 token；实际 token=%s id=%s" % (bool(user_tok), user_id))

    # ---------- 3. publicInfo 不含敏感字段 ----------
    r = call("GET", "/user/publicInfo/1")
    data = (r.get("_json") or {}).get("data") or {}
    userobj = data.get("user") if isinstance(data, dict) else None
    keys = sorted(userobj.keys()) if isinstance(userobj, dict) else []
    raw = r.get("_raw") or ""
    leak = [w for w in ("password", "phone", "email") if w in raw]
    pass3 = (r.get("_json") or {}).get("code") == "200" and isinstance(userobj, dict) and not leak
    rec("3.publicInfo 不含敏感字段", "GET /user/publicInfo/1 (匿名)", r,
        "PASS" if pass3 else "FAIL",
        "期望 data.user 不含 password/phone/email；实际 keys=%s 敏感出现=%s" % (keys, leak),
        extra={"user_keys": keys, "sensitive_found": leak})

    # ---------- 4. 旧默认密钥自签 ADMIN 必须 401 ----------
    old_secret = os.environ.get("OLD_SECRET", "")
    forged = forge_jwt("1-ADMIN", old_secret) if old_secret else None
    rec4_extra = {"old_secret_len": len(old_secret)}
    if forged:
        r = call("GET", "/user/selectAll", token=forged)
        code = (r.get("_json") or {}).get("code")
        pass4 = code == "401"
        rec("4.旧默认密钥自签 ADMIN 被拒", "GET /user/selectAll 携旧默认密钥签发的 1-ADMIN token", r,
            "PASS" if pass4 else "FAIL",
            "期望 code=401（验签失败），实际 code=%s；旧默认密钥长度=%d" % (code, len(old_secret)),
            extra=rec4_extra)
    else:
        pass4 = False
        rec("4.旧默认密钥自签 ADMIN 被拒", "GET /user/selectAll", {"_http": None, "_raw": "OLD_SECRET empty"},
            "FAIL", "OLD_SECRET 环境变量为空，无法构造旧默认密钥 token")

    # ---------- 5. 管理员正常访问（回归）----------
    r = call("GET", "/user/selectAll", token=admin_tok) if admin_tok else {"_http": None, "_raw": "no admin token"}
    pass5 = (r.get("_json") or {}).get("code") == "200"
    rec("5.管理员访问后台接口正常(回归)", "GET /user/selectAll 携合法 admin token", r,
        "PASS" if pass5 else "FAIL", "期望 code=200，实际 code=%s" % (r.get("_json") or {}).get("code"))

    # ---------- 准备：注册两个新用户用于越权/批量测试 ----------
    ua = "va_" + ts
    ub = "vb_" + ts
    reg_a = call("POST", "/register", body={"username": ua, "password": "pass123", "name": "验证A", "role": "USER"})
    reg_b = call("POST", "/register", body={"username": ub, "password": "pass123", "name": "验证B", "role": "USER"})
    la = call("POST", "/login", body={"username": ua, "password": "pass123", "role": "USER"})
    lb = call("POST", "/login", body={"username": ub, "password": "pass123", "role": "USER"})
    tokA = ((la.get("_json") or {}).get("data") or {}).get("token")
    tokB = ((lb.get("_json") or {}).get("data") or {}).get("token")
    idA = ((la.get("_json") or {}).get("data") or {}).get("id")
    idB = ((lb.get("_json") or {}).get("data") or {}).get("id")

    # A 创建博客
    titleA = "验证A的博客_" + ts
    ra = call("POST", "/blog/add", token=tokA, body={"title": titleA, "content": "<p>A的内容</p>"})
    # B 创建博客
    titleB = "验证B的博客_" + ts
    rb = call("POST", "/blog/add", token=tokB, body={"title": titleB, "content": "<p>B的内容</p>"})
    # 查各自博客 id
    def find_blog(tok, title):
        rr = call("GET", "/blog/selectUser?pageNum=1&pageSize=50", token=tok)
        lst = ((rr.get("_json") or {}).get("data") or {}).get("list") or []
        for b in lst:
            if b.get("title") == title:
                return b.get("id")
        return None
    blogA = find_blog(tokA, titleA)
    blogB = find_blog(tokB, titleB)
    print("PREP: idA=%s idB=%s blogA=%s blogB=%s" % (idA, idB, blogA, blogB))

    # ---------- 6. USER 自改 role=ADMIN 后仍为 USER ----------
    up = call("PUT", "/user/update", token=tokA,
              body={"id": idA, "role": "ADMIN", "status": "1", "password": "hacked", "name": "验证A改名"})
    sel = call("GET", "/user/selectById/%s" % idA, token=tokA)
    role_after = ((sel.get("_json") or {}).get("data") or {}).get("role")
    status_after = ((sel.get("_json") or {}).get("data") or {}).get("status")
    pass6 = (up.get("_json") or {}).get("code") == "200" and role_after == "USER" and status_after == "0"
    rec("6.USER 自改 role=ADMIN 后仍为 USER", "PUT /user/update tokenA {id:A,role:ADMIN,status:1,password:hacked}",
        up, "PASS" if pass6 else "FAIL",
        "期望 update code=200 且角色仍 USER、状态仍 0；实际 update code=%s role=%s status=%s" % (
            (up.get("_json") or {}).get("code"), role_after, status_after),
        extra={"role_after": role_after, "status_after": status_after})

    # ---------- 7. 普通用户删他人博客 403 ----------
    r = call("DELETE", "/blog/delete/%s" % blogA, token=tokB)
    code = (r.get("_json") or {}).get("code")
    existA = call("GET", "/blog/selectById/%s" % blogA)
    stillA = ((existA.get("_json") or {}).get("data")) is not None
    pass7 = code == "403" and stillA
    rec("7.普通用户删他人内容 403", "DELETE /blog/delete/%s 用 B 的 token 删 A 的博客(blogA=%s)" % (blogA, blogA), r,
        "PASS" if pass7 else "FAIL",
        "期望 code=403 且博客仍存在；实际 code=%s 仍存在=%s" % (code, stillA))

    # ---------- 8. 混合归属批量删除：全拒/全回滚，无部分提交 ----------
    r = call("DELETE", "/blog/delete/batch", token=tokB, body=[blogB, blogA])
    code = (r.get("_json") or {}).get("code")
    still_A = ((call("GET", "/blog/selectById/%s" % blogA).get("_json") or {}).get("data")) is not None
    still_B = ((call("GET", "/blog/selectById/%s" % blogB).get("_json") or {}).get("data")) is not None
    pass8 = code == "403" and still_A and still_B
    rec("8.混合归属批量删除 全拒/全回滚", "DELETE /blog/delete/batch tokenB [blogB(自有),blogA(他人)]", r,
        "PASS" if pass8 else "FAIL",
        "期望 code=403 且 blogA、blogB 均未被删（无部分提交）；实际 code=%s blogA在=%s blogB在=%s" % (code, still_A, still_B),
        extra={"blogA_exists": still_A, "blogB_exists": still_B})

    # ---------- 9. 回归：全自有批量删除成功（清理测试数据）----------
    r = call("DELETE", "/blog/delete/batch", token=tokB, body=[blogB])
    r2 = call("DELETE", "/blog/delete/batch", token=tokA, body=[blogA])
    codeB = (r.get("_json") or {}).get("code")
    codeA = (r2.get("_json") or {}).get("code")
    pass9 = codeB == "200" and codeA == "200"
    goneA = ((call("GET", "/blog/selectById/%s" % blogA).get("_json") or {}).get("data")) is None
    rec("9.回归：用户可删自有内容", "DELETE /blog/delete/batch tokenB [blogB] ; tokenA [blogA]", r,
        "PASS" if (pass9 and goneA) else "FAIL",
        "期望 code=200 且 blogA 已删除（清理测试数据）；实际 B=%s A=%s blogA已删=%s" % (codeB, codeA, goneA))

    summary = {
        "ts": ts,
        "total": len(RESULTS),
        "pass": sum(1 for x in RESULTS if x["verdict"] == "PASS"),
        "fail": sum(1 for x in RESULTS if x["verdict"] == "FAIL"),
        "results": RESULTS,
        "prep": {"idA": idA, "idB": idB, "blogA": blogA, "blogB": blogB, "ua": ua, "ub": ub},
    }
    with open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "_verify_results.json"), "w", encoding="utf-8") as f:
        json.dump(summary, f, ensure_ascii=False, indent=2)
    print("=" * 70)
    print("SUMMARY total=%d pass=%d fail=%d" % (summary["total"], summary["pass"], summary["fail"]))
    return 0 if summary["fail"] == 0 else 1

if __name__ == "__main__":
    sys.exit(main())
