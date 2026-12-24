# Name and texts are filled in when the kit is built, so quotes and apostrophes need no escaping in a shell command.
FROM python:3.14-alpine AS build
RUN pip install --no-cache-dir --root-user-action=ignore pyfiglet==1.0.4
COPY build.py /src/
COPY themes /src/themes
ARG NAME
ARG BANNER
ARG THEME
ARG VERBS
RUN python3 /src/build.py /out

# Only what is copied here is added to the sandbox.
FROM scratch
COPY --from=build /out/ /
COPY statusline.py setup.sh /opt/agent-look/
