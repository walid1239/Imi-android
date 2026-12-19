#!/usr/bin/env bash
set -eu

# Allow Production builds on main/master/lab/ai-studio for https://imi-chi.vercel.app
# and Preview builds on the approved branches only.
if [ "${VERCEL_ENV:-preview}" = "production" ]; then
  case "${VERCEL_GIT_COMMIT_REF:-}" in
    main|master|lab/ai-studio|lab/*)
      echo "Allowed IMI Production branch: ${VERCEL_GIT_COMMIT_REF}"
      exit 1
      ;;
    *)
      echo "Skipping Production deployment for non-release branch."
      exit 0
      ;;
  esac
fi

case "${VERCEL_GIT_COMMIT_REF:-}" in
  feature/imi-teacher-admin-preview|main|master|lab/ai-studio|lab/*)
    echo "Allowed IMI Preview source branch: ${VERCEL_GIT_COMMIT_REF}"
    exit 1
    ;;
  *)
    echo "Skipping IMI deployment for non-allowlisted branch."
    exit 0
    ;;
esac
