# uv comes from its official Docker Hub image. It downloads Python, in a build that runs on any Linux with glibc.
ARG PYTHON=3.14

FROM astral/uv:trixie-slim AS python
ARG PYTHON
# uv also creates a link for the minor version, so take the real folder.
RUN uv python install --no-bin --install-dir /download "${PYTHON}" \
 && mv "$(find /download -mindepth 1 -maxdepth 1 -type d -name 'cpython-*')" /opt/python \
 && cp "$(command -v uv)" "$(command -v uvx)" /opt/python/bin/
# Let pip install without a virtual environment too. The packages go to ~/.local.
RUN rm -f /opt/python/lib/python*/EXTERNALLY-MANAGED

# Only what is copied here is added to the sandbox.
FROM scratch
COPY --from=python /opt/python /opt/python
COPY setup.sh /opt/python-kit/setup.sh
