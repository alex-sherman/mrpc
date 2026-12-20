FROM node:22-alpine AS base
WORKDIR /usr/src/app

# install production dependencies
FROM base AS install
RUN mkdir -p /temp/prod
COPY package.json package-lock.json /temp/prod/
RUN cd /temp/prod && npm ci --omit=dev

# copy production dependencies and source code into final image
FROM base AS release
COPY --from=install /temp/prod/node_modules node_modules
COPY . .
RUN mkdir -p /usr/src/app/.data && chown -R node:node /usr/src/app/.data

USER node
ENV MRPC_PROXY_HOST=127.0.0.1 MRPC_PROXY_PORT=8080
EXPOSE 8080
ENTRYPOINT [ "npm", "run", "bridge", "--", "--storage-path=.data", "--log-level=INFO" ]