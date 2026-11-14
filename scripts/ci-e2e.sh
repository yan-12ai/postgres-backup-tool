#!/usr/bin/env bash
# End-to-end check used by CI: load sample data, back up, restore into a fresh
# database, and verify the restored data is identical to the source.
set -euo pipefail

JAR=$(ls target/postgres-backup-tool-*-all.jar)
export PGHOST=${PGHOST:-localhost} PGUSER=${PGUSER:-postgres} PGPASSWORD=${PGPASSWORD:-postgres}
PSQL="psql -v ON_ERROR_STOP=1 -q"
run() { java -jar "$JAR" "$@" --no-color; }

fingerprint() {
  $PSQL -d "$1" -tA -c "select md5(string_agg(t,'|')) from (
     select md5(string_agg(u::text, ',' order by id)) t from users u union all
     select md5(string_agg(p::text, ',' order by id)) from products p union all
     select md5(string_agg(o::text, ',' order by id)) from orders o) x"
}

echo "::group::Load sample data"
createdb shop
$PSQL -d shop -f sample/ecommerce_sample.sql
echo "::endgroup::"

run test-connection --db shop

rm -rf ci-backups
run backup --db shop --format sql --out ci-backups
run backup --db shop --format csv --out ci-backups
SQL=$(ls ci-backups/*.sql)
run validate --file "$SQL"

createdb shop_restored
run restore --db shop_restored --file "$SQL" --yes

SRC=$(fingerprint shop)
DST=$(fingerprint shop_restored)
echo "source   fingerprint: $SRC"
echo "restored fingerprint: $DST"
[ "$SRC" = "$DST" ] || { echo "::error::Restored data differs from source"; exit 1; }

COUNTS=$($PSQL -d shop_restored -tA -c "select (select count(*) from users)||'/'||(select count(*) from products)||'/'||(select count(*) from orders)")
echo "restored row counts (users/products/orders): $COUNTS"
[ "$COUNTS" = "1250/342/8730" ] || { echo "::error::Unexpected row counts"; exit 1; }

# a broken backup must roll back and leave the database untouched
sed 's/^COMMIT;$/INSERT INTO "public"."users" ("id") VALUES (1);\nCOMMIT;/' "$SQL" > ci-backups/broken.sql
if run restore --db shop_restored --file ci-backups/broken.sql --yes; then
  echo "::error::Broken restore should have failed"; exit 1
fi
[ "$(fingerprint shop_restored)" = "$SRC" ] || { echo "::error::Database changed after failed restore"; exit 1; }
echo "rollback check passed"

java -cp "$JAR" com.dbbackup.SelfTest | tail -1
echo "END-TO-END CHECKS PASSED"
