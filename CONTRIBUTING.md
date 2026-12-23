# Contributing to CrowPay

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-08 -->

## Make and verify a change

1. Set up [local development](docs/how-to/run-locally.md) and create a focused feature branch.
2. Write new project content in English. Follow the existing module boundaries and document why a non-obvious decision is necessary.
3. Update the [appropriate documentation](docs/crowpay.md) in the same pull request as the change. Update the [OpenAPI contract](docs/openapi.yaml) for API changes and regenerate the frontend types.
4. Run the checks relevant to the change. Record what you verified and any remaining work.

| Check | Working directory | Command |
| --- | --- | --- |
| Backend tests | `backend/backend` | `./mvnw.cmd test` |
| Frontend lint | `frontend` | `npm.cmd run lint` |
| Frontend build | `frontend` | `npm.cmd run build` |
| Edge scenarios | Project root | `./scripts/test-e2e.ps1` |
| Generate frontend API types | `frontend` | `npm.cmd run api:types` |

See the [test guide](test.md) for a dedicated test database and recorded results.

## Maintain the documentation

- Give each page one purpose. Use tutorials for guided learning, how-to guides for tasks, reference for lookup, and explanation for design decisions.
- Keep the authoritative fact in one place. Link to it from other pages. Maintain route definitions and response schemas in [OpenAPI](docs/openapi.yaml).
- Record the owner and last verification date on maintained guide pages. The CrowPay project maintainer owns the documentation review. Advance the verification date after checking the relevant commands, links, or application behavior.
- Add completed milestones to the [README development history](README.full.md#how-the-project-took-shape) and user-visible changes to the [changelog](CHANGELOG.md). Keep unreleased work under **Unreleased**. When publishing a release, use its version and date and preserve the preceding release notes.
- Review operating instructions quarterly. Archive superseded version-specific guidance and label it with the version it applies to.
- During review, check relative links, screenshots, command examples, and changed API operations. Automated link checks, API diffs, and stale-page alerts are future work.
