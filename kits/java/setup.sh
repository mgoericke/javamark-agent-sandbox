#!/bin/sh
# Runs once as root when the sandbox is created. $1: URL of a Maven mirror, or empty.
set -eu

# Links instead of a changed PATH: they work in every shell and leave the agent's own PATH alone.
for tool in /opt/java/openjdk/bin/* /opt/maven/bin/mvn /opt/gradle/bin/gradle; do
  if [ -x "$tool" ]; then ln -sf "$tool" /usr/local/bin/; fi
done

# Java has its own list of trusted certificates. Without the sbx proxy's certificate, requests fail for
# every host the proxy inserts a secret for.
ca=/usr/local/share/ca-certificates/proxy-ca.crt
if [ -f "$ca" ]; then
  /opt/java/openjdk/bin/keytool -importcert -noprompt -cacerts -storepass changeit -alias sbx-proxy -file "$ca"
else
  echo "java kit: $ca not found, Java will not trust the sbx proxy" >&2
fi

if [ -n "${1:-}" ]; then
  cat > /opt/maven/conf/settings.xml <<XML
<settings>
  <mirrors>
    <mirror>
      <id>mirror</id>
      <mirrorOf>*</mirrorOf>
      <url>$1</url>
    </mirror>
  </mirrors>
</settings>
XML
fi
