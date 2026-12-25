FROM node:26-alpine@sha256:5f34ae846dc28d3666d2929d94301a3cf79ca946c36f467525ee869dfb171e33 AS builder
ENV CI=true
WORKDIR /app
# relay-compiler needs glibc compatibility on Alpine
RUN apk add --no-cache gcompat libc6-compat
COPY package.json pnpm-lock.yaml pnpm-workspace.yaml docker/install-pnpm.mjs ./
RUN node install-pnpm.mjs
RUN pnpm install --frozen-lockfile
COPY . .
RUN pnpm run build
# nginx sends the compressed copy to browsers that accept it
RUN find dist -type f -size +1k \
    \( -name '*.js' -o -name '*.css' -o -name '*.html' -o -name '*.svg' -o -name '*.json' -o -name '*.wasm' -o -name '*.ttf' \) \
    -exec gzip -9 -k {} +

FROM nginxinc/nginx-unprivileged:1.30.6-alpine-slim@sha256:5d8bb9437d74a600ec5dbf90c035451c724dc33eac8d3a71078f6f8612c345f6
COPY docker/nginx.conf /etc/meitrex/nginx.conf
COPY docker/start.sh /usr/local/bin/start-frontend
COPY --from=builder /app/dist /srv/app
USER 1000:1000
EXPOSE 3000
# Settings are read at the start, see README.md. MEITREX_OIDC_AUTHORITY and
# MEITREX_STORAGE_PUBLIC_ENDPOINT are required.
# nginx finishes open requests on SIGQUIT.
STOPSIGNAL SIGQUIT
ENTRYPOINT []
CMD ["/usr/local/bin/start-frontend"]
