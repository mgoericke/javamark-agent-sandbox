# Go comes from the official Docker Hub image.
ARG GO=1

FROM golang:${GO}-trixie AS go
RUN mkdir -p /gopath/bin

# Only what is copied here is added to the sandbox. The sandbox already has both bin folders in its PATH.
FROM scratch
COPY --from=go /usr/local/go /usr/local/go
COPY --from=go --chown=1000:1000 /gopath /go
ENV GOPATH=/go
