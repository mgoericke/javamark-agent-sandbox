# Rust comes from the official Docker Hub image.
ARG RUST=1

FROM rust:${RUST}-slim-trixie AS rust
RUN rustup component add clippy rustfmt

# Only what is copied here is added to the sandbox.
FROM scratch
COPY --from=rust /usr/local/cargo/bin /opt/rust/bin
# Writable for the agent, so rustup can add toolchains and targets.
COPY --from=rust --chown=1000:1000 /usr/local/rustup /opt/rust/rustup
COPY setup.sh /opt/rust/setup.sh
ENV RUSTUP_HOME=/opt/rust/rustup
# "cargo install" puts programs into ~/.local/bin, which is in the PATH.
ENV CARGO_INSTALL_ROOT=/home/agent/.local
