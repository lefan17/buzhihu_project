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

# 先只拷 pom.xml 预拉依赖，源码变更时可复用这一层缓存（可选优化；失败会直接中止构建）
COPY buzhihu_project/springboot/pom.xml ./
RUN mvn -B -DskipTests dependency:go-offline

# 再拷源码并打包；产物名以 pom 的 finalName 为准，这里用通配查找，不写死版本号
COPY buzhihu_project/springboot/src ./src
RUN set -eux; \
    mvn -B -DskipTests package; \
    JAR="$(find target -maxdepth 1 -type f -name '*.jar' | head -n 1)"; \
    test -n "$JAR"; \
    cp "$JAR" /build/app.jar; \
    ls -lh /build/app.jar

# ---------- 运行阶段：JRE 17，非 root 用户运行 ----------
FROM eclipse-temurin:17-jre

ENV TZ=Asia/Shanghai \
    LANG=C.UTF-8 \
    JAVA_OPTS="-Xms256m -Xmx512m"

# curl 供容器健康检查（/actuator/health）与容器内排障使用；
# appuser 为非 root 运行账号；预建 /app/files 作为上传目录并授权。
RUN apt-get update \
 && apt-get install -y --no-install-recommends curl \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --system appuser \
 && useradd --system --gid appuser --home-dir /app --shell /usr/sbin/nologin appuser \
 && mkdir -p /app/files \
 && chown -R appuser:appuser /app

# 应用工作目录 /app：
#   - 上传文件落在 /app/files（后端 user.dir/files），compose 挂 uploads 卷到 /app/files
WORKDIR /app

COPY --from=build --chown=appuser:appuser /build/app.jar /app/app.jar

USER appuser

EXPOSE 9091

# JAVA_OPTS 由运行环境注入（compose 默认 -Xms256m -Xmx512m）；
# 用 exec 让 java 成为 PID 1，能正确接收 docker stop 的 SIGTERM 并优雅停机。
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
