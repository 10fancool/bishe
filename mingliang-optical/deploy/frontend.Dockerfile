FROM node:24-alpine AS build
WORKDIR /src
COPY frontend-v2 ./frontend-v2
ARG APP=customer
RUN cd frontend-v2 && npm ci && npm run build -w @ml/${APP}

FROM nginx:1.27-alpine
COPY deploy/nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /src/frontend-v2/apps/${APP}/dist /usr/share/nginx/html
EXPOSE 80
