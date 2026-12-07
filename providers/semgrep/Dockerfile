# Built once with network access; at review time it runs with --network none.
FROM semgrep/semgrep:latest
RUN adduser -D -u 65534 -h /tmp scanner 2>/dev/null || true
WORKDIR /src
