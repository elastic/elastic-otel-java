#!/bin/bash
# Creates a minimal domain, deploys the test application and starts the server.
# The domain setup follows Oracle's WebLogic container startup script:
# https://github.com/oracle/docker-images/blob/bc160242e2e4391b7d0e3988379bebe7bb521e0f/OracleWebLogic/dockerfiles/14.1.2.0/container-scripts/createAndStartEmptyDomain.sh#L38-L62

set -e

# Move the agent configuration from JAVA_TOOL_OPTIONS to JAVA_OPTIONS, which is the documented way to
# configure WebLogic and avoids instrumenting wlst and the helper JVMs started by the scripts.
export JAVA_OPTIONS="${JAVA_OPTIONS} ${JAVA_TOOL_OPTIONS}"
unset JAVA_TOOL_OPTIONS

export DOMAIN_HOME=/u01/oracle/user_projects/domains/$DOMAIN_NAME
PROPERTIES_FILE=/u01/oracle/properties/domain.properties
USER=$(awk '{print $1}' $PROPERTIES_FILE | grep username | cut -d '=' -f2)
PASS=$(awk '{print $1}' $PROPERTIES_FILE | grep password | cut -d '=' -f2)

wlst.sh -skipWLSModuleScanning -loadProperties $PROPERTIES_FILE /u01/oracle/create-wls-domain.py

mkdir -p ${DOMAIN_HOME}/servers/${ADMIN_NAME}/security/
mkdir -p ${DOMAIN_HOME}/autodeploy/
cp /u01/oracle/app.war ${DOMAIN_HOME}/autodeploy/app.war
chmod -R g+w ${DOMAIN_HOME}
echo "username=${USER}" >> ${DOMAIN_HOME}/servers/${ADMIN_NAME}/security/boot.properties
echo "password=${PASS}" >> ${DOMAIN_HOME}/servers/${ADMIN_NAME}/security/boot.properties

exec ${DOMAIN_HOME}/bin/startWebLogic.sh
