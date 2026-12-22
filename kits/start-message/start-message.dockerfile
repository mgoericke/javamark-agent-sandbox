# Written when the kit is built, so quotes and apostrophes in the text need no escaping in a shell command.
FROM python:3.14-alpine AS build
ARG TEXT
RUN mkdir -p /out/etc/claude-code/managed-settings.d \
 && python3 -c 'import json, os; print(json.dumps({"companyAnnouncements": [os.environ["TEXT"]]}))' \
    > /out/etc/claude-code/managed-settings.d/50-start-message.json

# A file of its own: sbx writes ~/.claude/settings.json from scratch whenever it creates a sandbox.
FROM scratch
COPY --from=build /out/ /
