# Builds and tests the console. The Makefile passes the images from versions.env.
# Author: Ignacio Rodriguez Caro
ARG NODE_IMAGE
ARG PLAYWRIGHT_IMAGE

FROM ${NODE_IMAGE} AS sources
WORKDIR /console
ENV NG_CLI_ANALYTICS=false PLAYWRIGHT_SKIP_BROWSER_DOWNLOAD=1
COPY package.json package-lock.json ./
# No package may run a program of its own while it installs.
RUN npm ci --ignore-scripts --no-audit --no-fund
COPY . .

FROM sources AS build
RUN npm run build

# The page that plays a recorded run without a server.
FROM sources AS build-replay
RUN npm run build:replay

FROM scratch AS replay
COPY --from=build-replay /console/dist/replay/browser /

# The files that core serves.
FROM scratch AS dist
COPY --from=build /console/dist/console/browser /

FROM sources AS test
CMD ["sh", "-c", "npm run lint && npm test"]

FROM ${PLAYWRIGHT_IMAGE} AS e2e
WORKDIR /console
COPY --from=build /console /console
COPY --from=build-replay /console/dist/replay /console/dist/replay
CMD ["npx", "playwright", "test"]
