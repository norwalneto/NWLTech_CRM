FROM node:22-alpine
WORKDIR /app
COPY --chown=node:node package.json server.mjs worker.mjs oauth.mjs business-tools.mjs whatsapp-tools.mjs search-tools.mjs ./
USER node
ENV NODE_ENV=production
CMD ["node","server.mjs"]
