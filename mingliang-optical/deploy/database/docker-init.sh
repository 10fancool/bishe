#!/bin/sh
# MySQL 容器首次初始化：按 SQL 编号全局顺序执行 schema/seed/demo/migration/repair。
set -eu

for dir in schema seed demo migration repair; do
  for file in /database/$dir/*.sql; do
    [ -f "$file" ] || continue
    echo "$(basename "$file")|$file"
  done
done | sort | while IFS='|' read -r name path; do
  echo "apply $name"
  mysql --protocol=socket -uroot -p"${MYSQL_ROOT_PASSWORD}" \
    --default-character-set=utf8mb4 < "$path"
done
