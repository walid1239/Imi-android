#!/usr/bin/env bash
set -eu

# IMI is Preview-only. Production is always skipped, independent of branch.
if [ "${VERCEL_ENV:-preview}" = "production" ]; then
  echo "Skipping Production deployment; IMI is Preview-only."
  exit 0
fi

case "${VERCEL_GIT_COMMIT_REF:-}" in
  feature/imi-teacher-admin-preview|lab/ai-studio|lab/imi-readiness-final-v13|main)
    echo "Allowed IMI Preview source branch: ${VERCEL_GIT_COMMIT_REF}"
    exit 1
    ;;
  *)
    echo "Skipping IMI deployment for non-allowlisted branch."
    exit 0
    ;;
esac
