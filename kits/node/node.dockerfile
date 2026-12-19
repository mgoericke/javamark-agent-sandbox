# Node.js and npm come from the official Docker Hub image.
ARG NODE=24

FROM node:${NODE}-trixie-slim AS node
# Corepack provides pnpm and Yarn. Node.js 26 no longer includes it.
RUN npm install -g --force corepack@latest
RUN mkdir -p /out/bin /out/lib \
 && cp -a /usr/local/bin/node /usr/local/bin/npm /usr/local/bin/npx /usr/local/bin/corepack /out/bin/ \
 && cp -a /usr/local/lib/node_modules /out/lib/ \
 && cp -a /usr/local/include /out/ \
 && PATH="/out/bin:$PATH" corepack enable --install-directory /out/bin
# Node.js 26 needs libatomic, which the sandbox may not have.
RUN ldd /out/bin/node | awk '/libatomic/ { print $3 }' | xargs -r -I{} cp -L {} /out/lib/

# Only what is copied here is added to the sandbox.
FROM scratch
COPY --from=node /out/ /opt/node/
COPY setup.sh /opt/node-kit/setup.sh
# Do not ask before downloading the pnpm or Yarn version a project needs.
ENV COREPACK_ENABLE_DOWNLOAD_PROMPT=0
