# Собирать из корня репозитория: общий bun.lock лежит там.
FROM oven/bun:1.4-alpine AS deps
WORKDIR /app
COPY package.json bun.lock ./
COPY apps/desktop/package.json ./apps/desktop/
COPY apps/relay/package.json ./apps/relay/
RUN bun install --frozen-lockfile --production --filter relay

FROM oven/bun:1.4-alpine
WORKDIR /app/apps/relay
ENV NODE_ENV=production
COPY --from=deps /app/node_modules /app/node_modules
COPY --from=deps /app/apps/relay/node_modules ./node_modules
COPY apps/relay/package.json apps/relay/tsconfig.json ./
COPY apps/relay/src ./src
# Папка данных на хосте должна принадлежать этому же uid.
USER bun
EXPOSE 3000
CMD ["bun", "src/main.ts"]
