# RupeeTrack test plan

## Scope

Validate that users can record and review INR transactions, understand monthly reports, and safely review locally imported SMS suggestions. Use fictional data only; never paste actual bank SMS, account identifiers, OTPs or personal financial information into issues or screenshots.

## Automated checks

Run `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` (use `gradlew.bat` on Windows). The current JUnit suite covers representative INR debit formats, already-imported message IDs, mandates, future debits, credits, zero amounts and missing amounts. These are unit checks, not device or end-to-end tests.

## Manual regression checklist

These are proposed cases, not claims of completed execution. Record date, device, Android version, build and actual results for each run.

| ID | Scenario | Expected result |
| --- | --- | --- |
| TX-01 | Add an expense with amount, category, date, account and note. | Entry appears with correct fields and in its month's expense total. |
| TX-02 | Edit an entry's type, amount, category, date and account. | Changes persist after reopening; relevant lists and totals reflect the change. |
| TX-03 | Mark an expense as Transfer. | Entry remains visible but is excluded from expense totals and charts. |
| TX-04 | Delete an entry and confirm; cancel a separate deletion. | Confirmed entry is removed; cancelled entry remains. |
| TX-05 | Enter blank category, invalid date, zero or negative amount. | Validation prevents saving and explains the problem. |
| NAV-01 | Open each dashboard total, category and account. | The matching transactions for the selected month appear; Back returns to the dashboard. |
| NAV-02 | Open an Insights category, pie slice and month bar. | The matching transactions appear; Back returns to Insights. |
| NAV-03 | Search and filter the entries list. | Only entries matching the selected filter and search appear. |
| SMS-01 | Deny SMS permission and try manual entry. | Import is unavailable; manual entry still works. |
| SMS-02 | On a disposable test device with synthetic SMS, import twice. | Recognised messages appear once; importing again creates no duplicate IDs. |
| SMS-03 | Delete an imported entry and re-import. | The deleted SMS does not reappear. |
| SMS-04 | Compare a sample of imports against a synthetic statement. | Amounts and dates match; any incorrect classification can be edited. |
| UI-01 | Switch between light, dark and system themes; relaunch. | Controls and text remain legible and the selection persists. |
| UI-02 | Rotate or recreate the activity while on a detail view. | App remains usable and does not show an invalid selection or crash. |
| UI-03 | Test a small screen, large system font and keyboard-open editor. | Controls remain reachable; text is readable and no content is obscured. |

## Known limitations and follow-up

- Import is heuristic, may miss or misidentify transactions, and does not deduplicate separate alerts for the same payment. Manual review remains necessary.
- Bank/card labels are inferred only from some message formats; unrecognised entries must be assigned manually.
- Automated device/UI tests, accessibility testing, broad device coverage, performance tests and security review remain future work.
- Some previously imported entries may contain mistakes and are not retroactively reclassified.
