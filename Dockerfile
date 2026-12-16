# renovate: datasource=github-releases depName=microsoft/ApplicationInsights-Java
ARG APP_INSIGHTS_AGENT_VERSION=3.7.10

# Application image

FROM hmctsprod.azurecr.io/base/java:25-distroless

# Change to non-root privilege
USER hmcts

COPY lib/applicationinsights.json /opt/app/
COPY lib/appinsights-connection-string /mnt/secrets/civil/appinsights-connection-string
COPY build/libs/civil-service.jar /opt/app/
# The CCD definition snapshots the decentralised runtime reads, from Jenkins' dumpCCDDefinitions, at the path it reads
# them from relative to /opt/app.
COPY build/cftlib/definition-snapshots/*.json /opt/app/build/cftlib/definition-snapshots/

EXPOSE 4000
CMD [ "civil-service.jar" ]
