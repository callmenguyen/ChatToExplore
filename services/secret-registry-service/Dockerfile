# syntax=docker/dockerfile:1
# secret-registry-service (ADR 0018). Build context = repository root.
# The image also carries secret-env, which every other image copies (compose additional_contexts).
FROM golang:1.27-alpine AS build
WORKDIR /src
COPY libs/protocol-go libs/protocol-go
COPY services/secret-registry-service services/secret-registry-service
WORKDIR /src/services/secret-registry-service
RUN --mount=type=cache,target=/root/.cache/go-build \
    CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/secret-registry ./cmd/secret-registry \
 && CGO_ENABLED=0 go build -trimpath -ldflags="-s -w" -o /out/secret-env ./cmd/secret-env \
 && mkdir -p /out/data /out/key

FROM gcr.io/distroless/static-debian12:nonroot
COPY --from=build /out/secret-registry /out/secret-env /usr/local/bin/
# named volumes start as copies of these empty, private directories owned by the nonroot user (65532)
COPY --from=build --chown=65532:65532 --chmod=0700 /out/data /data
COPY --from=build --chown=65532:65532 --chmod=0700 /out/key /key
USER 65532:65532
ENTRYPOINT ["secret-registry"]
CMD ["serve"]
