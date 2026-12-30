# Requirements coverage (URS FR001 to FR070)

Updated after the requirements-completion implementation. "Met" means the feature
is present in the code, not that it has been verified against production providers.
The detailed use-case business rules and URS sequence diagrams have not been
independently re-audited.

**67 met, 3 partial, 0 missing** based on the previous checklist plus the changes below.
The tally is not a substitute for validating every detailed URS rule.

## Partial
| ID | Requirement | What remains |
|---|---|---|
| FR003 | Password reset and recovery | Delegated to Auth0; not verified on a real tenant |
| FR033 | Configure public duration | Duration is package-controlled; the end-to-end admin workflow has not been verified |
| FR058 | Mobile money and bank payments | M-Pesa and Paystack flows are implemented; live provider credentials and settlement remain unverified |

## Completed in the requirements-completion work
- FR051: selected media export enforces package photo, video and storage limits.
- FR052: administrators configure retention; expired content is purged after the configured retention period.
- FR053: families can request restoration and administrators can review it; restored content is private and is not automatically republished.
- FR061: same-kind package upgrades quote a prorated credit from the remaining paid term.
- FR067: moderators can remove individual media with a reason and audit record.
- FR068: administrators can request date-bounded activity, payment, revenue and storage reports.
- FR069: administrators can edit all notification templates and channel preferences, and configure expiry/archive reminder timing and SMS availability.

## Notifications
The database catalog contains all 66 IDs (DLP-NOT001 to DLP-NOT066). Forty
event IDs currently have application triggers. The remaining 26 catalog entries
are not emitted by application code; Auth0-owned identity events are intentionally
not duplicated. Four messages (018, 036, 037 and 038) were not readable in the
supplied URS text and are marked as placeholders that must be configured before
enabling delivery.
SMS is queued as a separate channel and depends on configured Onfon credentials;
delivery receipts are not supported. Email delivery mode and live SMS delivery
have not been verified against production services.
