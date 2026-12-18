# The box of --runtime dind: an own Docker daemon for the compose stack and its tools
FROM docker:29-dind

ENV DOCKER_TLS_CERTDIR=""

COPY daemon.json /etc/docker/daemon.json
COPY --chmod=755 entrypoint.sh /usr/local/bin/flnet-dind-entrypoint.sh

ENTRYPOINT ["flnet-dind-entrypoint.sh"]
