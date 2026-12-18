# Creates a minimal WebLogic domain with a single admin server, executed with wlst.sh
# 'username' and 'password' are provided by the properties file loaded by wlst

import os

domain_name = os.environ.get('DOMAIN_NAME', 'base_domain')
admin_name = os.environ.get('ADMIN_NAME', 'AdminServer')
admin_listen_port = int(os.environ.get('ADMIN_LISTEN_PORT', '7001'))
domain_path = '/u01/oracle/user_projects/domains/%s' % domain_name
production_mode = os.environ.get('PRODUCTION_MODE', 'dev')

readTemplate('/u01/oracle/wlserver/common/templates/wls/wls.jar')
set('Name', domain_name)
setOption('DomainName', domain_name)

cd('/Servers/AdminServer')
set('Name', admin_name)
set('ListenAddress', '')
set('ListenPort', admin_listen_port)

cd(('/Security/%s/User/weblogic') % domain_name)
cmo.setName(username)
cmo.setPassword(password)

# Allow anonymous T3 (remote RMI) requests to make testing easier, this is not suitable for
# production use. The test app calls a remote EJB from a servlet thread, which has no authenticated
# subject. When anonymous T3 is disabled (default), WebLogic applies its filter for unauthenticated
# deserialization to the EJB stub returned by the remote server and rejects it.
cd('/SecurityConfiguration/%s' % domain_name)
try:
    set('RemoteAnonymousRmiT3Enabled', true)
except Exception, e:
    # attribute not available in older versions, which do not apply the filter
    print('RemoteAnonymousRmiT3Enabled not set: %s' % e)

setOption('OverwriteDomain', 'true')
setOption('ServerStartMode', production_mode)

writeDomain(domain_path)
closeTemplate()
exit()
