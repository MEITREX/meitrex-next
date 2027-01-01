# Loads the demo data from inside the network of Docker Compose, so that ./demo needs nothing but Docker.
FROM node:26-alpine@sha256:5f34ae846dc28d3666d2929d94301a3cf79ca946c36f467525ee869dfb171e33
RUN apk add --no-cache git
WORKDIR /demo
COPY . .
USER node
CMD ["node", "container.mjs"]
