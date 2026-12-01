FROM node:22-alpine

# Mirrors the repository layout so src/index.js finds ../../proto in the container too.
WORKDIR /app/api-gateway
COPY api-gateway/package.json api-gateway/package-lock.json ./
RUN npm ci --omit=dev
COPY proto/ /app/proto/
COPY api-gateway/src/ ./src/
EXPOSE 8080
CMD ["node", "src/index.js"]
