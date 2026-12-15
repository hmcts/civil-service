##
## Read-only PostgreSQL login for SDP (MI reporting) on Civil's case data.
##
## The case data is in the ccd schema of the cmc database on cmc-db-v15-<env>,
## written by civil-service through the CCD SDK. The login gets CONNECT on the
## database and USAGE + SELECT on the ccd schema only. Nothing in public (the
## CMC claim store and civil-service's own tables) is granted.
##
## The username and password go to the cmc-<env> vault, next to the cmc DB's
## own credentials. They are copied to SDP's mi-vault-<env> by hand, as ET's were.
##
## Modelled on et-ccd-callbacks' sdp_reader (hmcts/et-ccd-callbacks#3389).
##

locals {
  sdp_reader_name = "sdp_reader"
  sdp_database    = "cmc"
  sdp_schema      = "ccd"

  # Environments whose cmc database holds the Civil case data.
  sdp_enabled = contains(["aat", "demo", "perftest", "ithc", "prod"], var.env)
}

# Connects as the cmc server admin, the role civil-service and its CCD SDK
# migrations run as, so it owns the ccd tables. The server is private: the
# Jenkins agent running terraform apply needs network access to it.
provider "postgresql" {
  host            = data.azurerm_key_vault_secret.db_host_v15_secret.value
  port            = 5432
  database        = local.sdp_database
  username        = data.azurerm_key_vault_secret.db_username_v15_secret.value
  password        = data.azurerm_key_vault_secret.db_password_v15_secret.value
  sslmode         = "require"
  connect_timeout = 30
}

# Alphanumerics plus - and _ only, so the password needs no quoting in a
# connection string or a shell.
resource "random_password" "sdp_reader" {
  count = local.sdp_enabled ? 1 : 0

  length           = 32
  special          = true
  override_special = "-_"
}

resource "postgresql_role" "sdp_reader" {
  count = local.sdp_enabled ? 1 : 0

  name                = local.sdp_reader_name
  login               = true
  password_wo         = random_password.sdp_reader[0].result
  password_wo_version = random_password.sdp_reader[0].id

  superuser                 = false
  create_database           = false
  create_role               = false
  inherit                   = false
  replication               = false
  bypass_row_level_security = false
  connection_limit          = 20
}

resource "postgresql_grant" "sdp_reader_database_connect" {
  count = local.sdp_enabled ? 1 : 0

  database    = local.sdp_database
  role        = postgresql_role.sdp_reader[0].name
  object_type = "database"
  privileges  = ["CONNECT"]
}

resource "postgresql_grant" "sdp_reader_ccd_schema" {
  count = local.sdp_enabled ? 1 : 0

  database    = local.sdp_database
  role        = postgresql_role.sdp_reader[0].name
  schema      = local.sdp_schema
  object_type = "schema"
  privileges  = ["USAGE"]
}

resource "postgresql_grant" "sdp_reader_ccd_tables" {
  count = local.sdp_enabled ? 1 : 0

  database    = local.sdp_database
  role        = postgresql_role.sdp_reader[0].name
  schema      = local.sdp_schema
  object_type = "table"
  privileges  = ["SELECT"]
}

# Tables that later CCD SDK migrations add to ccd become readable too.
resource "postgresql_default_privileges" "sdp_reader_ccd_tables" {
  count = local.sdp_enabled ? 1 : 0

  database    = local.sdp_database
  owner       = data.azurerm_key_vault_secret.db_username_v15_secret.value
  role        = postgresql_role.sdp_reader[0].name
  schema      = local.sdp_schema
  object_type = "table"
  privileges  = ["SELECT"]
}

resource "azurerm_key_vault_secret" "sdp_postgres_readonly_user" {
  count = local.sdp_enabled ? 1 : 0

  name         = "sdp-postgres-readonly-user"
  value        = postgresql_role.sdp_reader[0].name
  key_vault_id = data.azurerm_key_vault.cmc_vault.id
}

resource "azurerm_key_vault_secret" "sdp_postgres_readonly_password" {
  count = local.sdp_enabled ? 1 : 0

  name         = "sdp-postgres-readonly-password"
  value        = random_password.sdp_reader[0].result
  key_vault_id = data.azurerm_key_vault.cmc_vault.id
}
