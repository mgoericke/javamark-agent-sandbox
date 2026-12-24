# Only the setup script. It generates new fake values for every sandbox and deletes itself afterwards.
FROM scratch
COPY plant.sh /opt/honeytoken-kit/plant.sh
