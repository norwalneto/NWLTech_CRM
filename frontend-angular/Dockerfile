FROM node:24-bookworm-slim AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci --no-audit --no-fund
COPY . .
RUN npm run build

FROM node:24-bookworm-slim AS runtime
ENV NODE_ENV=production PORT=8080
WORKDIR /app
COPY --from=build --chown=node:node /app/dist/frontend-angular/browser ./dist/frontend-angular/browser
COPY --chown=node:node gateway/server.mjs ./gateway/server.mjs
USER node
EXPOSE 8080
CMD ["node", "gateway/server.mjs"]
