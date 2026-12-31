# syntax=docker/dockerfile:1
# ============================================================
# 不止乎 · 后端镜像（Spring Boot 3.5.16 / Java 17，多阶段构建）
#
# 构建上下文必须是仓库根（不是 deploy/ 目录）：
#   docker build -f deploy/backend.Dockerfile -t buzhihu-backend:latest .
# 或在 deploy/ 目录下执行：
#   docker build -f backend.Dockerfile -t buzhihu-backend:latest ..
# docker compose 中已写好：context: ..  dockerfile: deploy/backend.Dockerfile
# ============================================================

# ---------- 构建阶段：Maven 3.9 + JDK 17 ----------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /build

# 拷入 pom 与源码后直接打包（不单独执行 dependency:go-offline：它会向多个第三方仓库逐项探测
# BOM/插件元数据，2026-12-30 本机构建时约 575 秒（近 10 分钟）仍未结束；直接 package 让 Maven 只解析实际用到的依赖）。
# 产物名以 pom 的 finalName 为准，这里用通配查找，不写死版本号
COPY buzhihu_project/springboot/pom.xml ./
COPY buzhihu_project/springboot/src ./src
# Maven 设置：只把 central 镜像到阿里云公共仓库（与本地 ~/.m2/settings.xml 一致，避免直连中央仓库握手失败）
COPY deploy/maven-settings.xml ./maven-settings.xml
# 依赖缓存挂载：/root/.m2/repository 跨构建复用（不写入镜像层），改代码后重建不再重新下载依赖
RUN --mount=type=cache,target=/root/.m2/repository set -eux; \
    mvn -B -s maven-settings.xml -DskipTests package; \
    JAR="$(find target -maxdepth 1 -type f -name '*.jar' | head -n 1)"; \
    test -n "$JAR"; \
    cp "$JAR" /build/app.jar; \
    ls -lh /build/app.jar

# ---------- 运行阶段：JRE 17，非 root 用户运行 ----------
FROM eclipse-temurin:17-jre

ENV TZ=Asia/Shanghai \
    LANG=C.UTF-8 \
    JAVA_OPTS="-Xms256m -Xmx512m" \
    UPLOAD_DIR=/app/files

# 基础镜像（Ubuntu 系 temurin）自带 useradd/groupadd、bash 与 tzdata，本阶段不调用 apt-get
# （2026-12-30 本机构建时 security.ubuntu.com 返回 502 Bad Gateway，依赖 apt 会阻塞镜像构建）。
# 容器健康检查改用 bash 内建 /dev/tcp 探测 actuator（见 docker-compose.yml backend.healthcheck），无需安装 curl。
# appuser 为非 root 运行账号；预建 /app/files 作为上传目录并授权。
RUN groupadd --system appuser \
 && useradd --system --gid appuser --home-dir /app --shell /usr/sbin/nologin appuser \
 && mkdir -p /app/files \
 && chown -R appuser:appuser /app

# 应用工作目录 /app：
#   - 上传文件落在 /app/files（后端 user.dir/files），compose 挂 uploads 卷到 /app/files
WORKDIR /app

COPY --from=build --chown=appuser:appuser /build/app.jar /app/app.jar

# 种子演示素材（manager.sql 直接引用的头像与封面）预置进镜像 /app/files：
# compose 首次创建空命名卷 uploads 时 Docker 会把镜像该目录内容复制进卷，新环境的种子头像/封面不再 404。
COPY --chown=appuser:appuser buzhihu_project/files/1697438073596-avatar.png buzhihu_project/files/1744708788527-bingyin.jpg /app/files/

USER appuser

EXPOSE 9091

# JAVA_OPTS 由运行环境注入（compose 默认 -Xms256m -Xmx512m）；
# 用 exec 让 java 成为 PID 1，能正确接收 docker stop 的 SIGTERM 并优雅停机。
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
