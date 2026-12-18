#!/usr/bin/env bash
set -euo pipefail
umask 077

die() {
  printf '%s\n' "$*" >&2
  exit 1
}

bundle_dir=$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)
export KKAGONG_DEPLOY_ROOT=${KKAGONG_DEPLOY_ROOT:-/opt/kkagong}
[[ $KKAGONG_DEPLOY_ROOT == /* && $KKAGONG_DEPLOY_ROOT != / ]] || die 'Set an absolute production directory.'
env_file=$KKAGONG_DEPLOY_ROOT/.env
[[ -f $env_file && -r $env_file ]] || die "Create the production .env on the server at $env_file."
image=${1:-$(<"$bundle_dir/image-uri")}
if [[ ! $image =~ ^[0-9]{12}\.dkr\.ecr\.([a-z0-9-]+)\.amazonaws\.com/[a-z0-9][a-z0-9._/-]*@sha256:[0-9a-f]{64}$ ]]; then
  die 'Deployment requires a private ECR image URI with a SHA-256 digest.'
fi
region=${BASH_REMATCH[1]}
export KKAGONG_RELEASE_IMAGE=$image
project=${KKAGONG_COMPOSE_PROJECT_NAME:-kkagong-production}
nginx_dir=$KKAGONG_DEPLOY_ROOT/nginx
route=$nginx_dir/active.conf
proxy_url=http://127.0.0.1:18080
mkdir -p -- "$nginx_dir"

# Share the lock with manual deployments. CodeDeploy's ValidateService hook also uses it.
exec 9>"$KKAGONG_DEPLOY_ROOT/deploy.lock"
flock -n 9 || die 'Another backend deployment is in progress.'

compose() {
  docker compose --project-name "$project" --project-directory "$KKAGONG_DEPLOY_ROOT" \
    --env-file "$env_file" -f "$bundle_dir/compose.prod.yml" "$@"
}

running_container() {
  compose ps --status running -q "$1"
}

slot_image() {
  local container
  container=$(running_container "was-$1") || return 1
  [[ -n $container ]] || return 1
  docker inspect --format '{{.Config.Image}}' "$container"
}

proxy_slot() {
  curl --fail --silent --max-time 3 "$proxy_url/slot"
}

proxy_ready() {
  curl --fail --silent --max-time 3 --dump-header - --output /dev/null "$proxy_url/health" |
    tr -d '\r' | grep -Fxi "X-Kkagong-Slot: $1" >/dev/null
}

reload_nginx() {
  compose exec -T nginx nginx -t -c /etc/nginx/kkagong/nginx.conf &&
    compose exec -T nginx nginx -s reload -c /etc/nginx/kkagong/nginx.conf
}

wait_for() {
  local attempts=$1
  shift
  while (( attempts > 0 )); do
    if "$@"; then
      return 0
    fi
    attempts=$((attempts - 1))
    sleep 2
  done
  return 1
}

if [[ ${LIFECYCLE_EVENT:-} == ValidateService ]]; then
  current=$(proxy_slot)
  [[ $current == blue || $current == green ]] || die 'Nginx does not report a valid active WAS slot.'
  [[ $(slot_image "$current") == "$image" ]] && proxy_ready "$current" \
    || die 'The active WAS image or readiness check does not match this release.'
  exit 0
fi

current=
nginx_container=$(running_container nginx)
if [[ -n $nginx_container ]]; then
  current=$(proxy_slot) || die 'Cannot determine the active WAS from Nginx.'
  [[ $current == blue || $current == green ]] || die 'Nginx does not report a valid active WAS slot.'
elif [[ -e $route ]]; then
  die 'Nginx is stopped in an existing deployment. Restore the proxy before deploying.'
fi

if [[ $current == blue ]]; then
  target=green
  target_port=18082
else
  target=blue
  target_port=18081
fi

if [[ -n $current && $(slot_image "$current") == "$image" ]] && proxy_ready "$current"; then
  standby=$(running_container "was-$target")
  if [[ -n $standby ]]; then
    sleep 10
    compose stop "was-$target"
  fi
  printf 'Image already serving on %s.\n' "$current"
  exit 0
fi

# Refuse to start a second PostgreSQL process on the existing data volume.
db_volume=$(compose config --format json | jq -er '.volumes.postgres_data.name')
docker volume inspect "$db_volume" >/dev/null
db_container=$(running_container db)
volume_users=$(docker ps --no-trunc -q --filter "volume=$db_volume")
for container in $volume_users; do
  [[ -n $db_container && $container == "$db_container"* ]] \
    || die "The PostgreSQL volume $db_volume is in use by another running container."
done

backup=$(mktemp -d "$nginx_dir/.deploy.XXXXXXXX")
candidate_started=0
switch_started=0
committed=0

install_config() {
  cp -- "$1" "$backup/config.new" && mv -f -- "$backup/config.new" "$2"
}

write_route() {
  printf 'default %s;\n' "$1" > "$backup/route.new" && mv -f -- "$backup/route.new" "$route"
}

finish() {
  local result=$? route_safe=1
  trap - EXIT
  if (( result != 0 && committed == 0 )); then
    if (( switch_started )); then
      if [[ -n $current ]]; then
        if ! install_config "$backup/nginx.conf" "$nginx_dir/nginx.conf" || ! write_route "$current" \
          || ! reload_nginx || ! wait_for 10 proxy_ready "$current"; then
          route_safe=0
          printf 'Could not verify the restored Nginx route. Both WAS slots were left available for recovery.\n' >&2
        fi
      elif compose stop nginx; then
        rm -f -- "$route"
      else
        route_safe=0
      fi
    fi
    if (( route_safe && candidate_started )); then
      compose stop "was-$target" || true
    fi
  fi
  rm -rf -- "$backup"
  exit "$result"
}
trap finish EXIT
trap 'exit 143' TERM
trap 'exit 130' INT

# The instance profile supplies ECR credentials. Keep Docker login data in the temporary directory.
registry=${image%%/*}
mkdir -- "$backup/docker"
aws ecr get-login-password --region "$region" |
  docker --config "$backup/docker" login --username AWS --password-stdin "$registry"
docker --config "$backup/docker" pull "$image"

compose up -d --no-deps --no-recreate --wait --wait-timeout 60 db
candidate_started=1
compose up -d --no-deps --pull never "was-$target"
wait_for 45 curl --fail --silent --max-time 3 --output /dev/null \
  "http://127.0.0.1:$target_port/actuator/health/readiness" \
  || die "WAS $target did not become ready."

# Keep the old WAS available until the new route has served a successful readiness check.
if [[ -n $current ]]; then
  [[ -f $nginx_dir/nginx.conf ]] || die 'The running Nginx configuration is missing.'
  cp -- "$nginx_dir/nginx.conf" "$backup/nginx.conf"
fi
switch_started=1
install_config "$bundle_dir/nginx.conf" "$nginx_dir/nginx.conf"
write_route "$target"
if [[ -n $current ]]; then
  reload_nginx
else
  compose up -d --no-deps --no-recreate nginx
fi
wait_for 12 proxy_ready "$target" || die "Nginx did not route to the healthy $target WAS."
committed=1

if [[ -n $current ]]; then
  # Let old Nginx workers finish in-flight requests before stopping the previous WAS.
  sleep 10
  compose stop "was-$current"
fi
printf 'Deployment complete. Active WAS: %s\n' "$target"
