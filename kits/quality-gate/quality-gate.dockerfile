ARG GITLEAKS=8.30.1
FROM zricethezav/gitleaks:v${GITLEAKS} AS gitleaks

FROM scratch
COPY --from=gitleaks /usr/bin/gitleaks /usr/local/bin/gitleaks
COPY setup.sh quality-gate /opt/quality-gate/
COPY hooks/pre-commit /opt/quality-gate/hooks/pre-commit
