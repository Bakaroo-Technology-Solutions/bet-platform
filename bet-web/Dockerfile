FROM node:22-alpine AS build
WORKDIR /workspace
COPY bet-web/package.json bet-web/package-lock.json ./
RUN npm ci
COPY bet-web/ ./
RUN npm run build

FROM nginxinc/nginx-unprivileged:1.27-alpine
COPY infrastructure/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /workspace/dist /usr/share/nginx/html
EXPOSE 8080
