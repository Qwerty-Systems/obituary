# Requirements coverage (URS FR001 to FR070)

Checked by reading the code. "Met" does not mean tested.
Not checked: the detailed use-case business rules and the URS sequence diagrams.

**60 met, 9 partial, 1 missing.** FR009, FR018 and FR048 were added during this check.

## Missing
| ID | Requirement | State |
|---|---|---|
| FR069 | Admins configure notifications and expiry reminders | Timing and SMS on/off are in Settings; wording is fixed |

## Partial
| ID | Requirement | What is lacking |
|---|---|---|
| FR003 | Password reset and recovery | Left to Auth0; not verified on a real tenant |
| FR033 | Configure public duration | Set only by the package bought |
| FR051 | Download content within package limits | Owner export works; package limits are not applied |
| FR052 | Configurable retention | Archive period only; no retention or deletion policy |
| FR053 | Preservation or restoration | Archiving can be bought; no restoration request |
| FR058 | Mobile money and bank payments | Bank and card via Paystack added; not yet tested with a Paystack account |
| FR061 | Upgrade a package | Buy another package; no credit for the earlier one |
| FR067 | Suspend or remove violating content | Memorials and reports only; admins cannot remove a single photo |
| FR068 | Reports | Current totals and CSV export of admin lists; no reports by period |

## Met
FR001, FR002, FR004 to FR023 to FR032, FR034 to FR050, FR054 to FR057, FR059, FR060, FR062 to FR066, FR070.

## Notifications
The URS catalogue has 66 templates (DLP-NOT001 to 066). The code refers to 9.
There is no SMS sending.
