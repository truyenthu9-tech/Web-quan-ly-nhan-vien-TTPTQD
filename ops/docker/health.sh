#!/bin/bash
set -eu
exec 3<>"/dev/tcp/127.0.0.1/${HEALTH_PORT}"
printf 'GET /actuator/health HTTP/1.0\r\nHost: localhost\r\n\r\n' >&3
read -r response <&3
[[ "$response" == HTTP/*" 200 "* ]]
