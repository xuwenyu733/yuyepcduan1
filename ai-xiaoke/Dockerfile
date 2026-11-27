# AI 小科 LLM 代理（独立 Node 服务，挂载 /llm/* 中间件）
FROM node:20-alpine

WORKDIR /app

# 仅需运行 server.mjs + knowledge；不跑 Vite 前端
COPY app/package.json ./
RUN npm install --omit=dev --no-audit --no-fund || npm install --no-audit --no-fund

COPY app/ ./

ENV HOST=0.0.0.0
ENV PORT=5190
# 容器内默认走 Docker 服务名；compose 可覆盖
ENV SMART_ENTRY_BACKEND=http://host.docker.internal:48181

EXPOSE 5190
CMD ["node", "server.mjs"]
