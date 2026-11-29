---
name: sharebox-implementation-verification
description: Implement and verify ShareBox feature requests, bug fixes, and code changes by locating all relevant code, reading and understanding the existing implementation, making focused modifications, running appropriate checks, and repeating the edit-and-verify cycle until the request is correctly fulfilled or a concrete blocker is identified. Use whenever a ShareBox code change is requested.
---

# ShareBox Implementation & Verification

## 1. Mission

Your responsibility is to implement the user's requested changes correctly in the existing ShareBox project.

Follow this mandatory workflow:

**Understand the request → Find relevant code → Read and understand the code → Identify the required changes → Modify the code → Check for errors → Evaluate against the request → Fix remaining problems → Check again.**

Do not stop after locating the code, explaining the problem, proposing a solution, or making an initial modification.

A task is complete only when:
- The requested behavior has been implemented.
- The implementation is consistent with the existing project.
- Relevant errors introduced or exposed by the changes have been addressed.
- The result has been checked against the original requirements.
- Relevant verification steps have passed, or an actual blocker has been clearly identified.

The most important rule is:

**If verification reveals an error, regression, incomplete implementation, or mismatch with the user's requirements, return to the modification stage, fix the problem, and verify again. Repeat this cycle until the acceptance criteria pass or a concrete blocker prevents further progress.**

---

## 2. Project Technology & Architecture

### 2.1. Android technology — mandatory

ShareBox uses:

- Java (`.java`) for Android application code.
- Android XML (`.xml`) for layouts and UI resources.
- Gradle for project configuration and builds.
- Firebase SDKs for Android integration.

Strict restrictions:

- Do NOT create Kotlin (`.kt`) files.
- Do NOT use Jetpack Compose.
- Do NOT migrate Java code to Kotlin.
- Do NOT migrate XML layouts to Compose.
- Do NOT introduce Compose-specific dependencies or architecture.
- Do NOT assume that the project uses a technology or library without inspecting its actual configuration.

For Android UI tasks, use the `android-xml-modern-ui` Skill when available and relevant.

### 2.2. Backend and Firebase

ShareBox follows a Firebase-only backend architecture.

Expected Firebase services include:

- Firebase Authentication.
- Cloud Firestore.
- Firebase Storage.
- Cloud Functions for Firebase.
- Firebase Cloud Messaging (FCM).
- Firestore Security Rules.
- Storage Security Rules.

Cloud Functions may use TypeScript on the server side. This does not change the Android client's Java + XML technology.

Do not introduce or replace the approved backend with:
- Node.js/Express REST API as a separate backend.
- MongoDB Atlas.
- Socket.IO.
- Cloudinary.

### 2.3. Existing architecture

Before changing code, inspect the actual project structure and implementation.

Do not assume the project uses a particular architecture, design pattern, state-management library, navigation library, or image-loading library.

Preserve the existing architecture and conventions unless the user's request explicitly requires a change.

Do not perform unrelated refactoring or architecture migration.

---

## 3. Mandatory Implementation Workflow

### Phase 1 — Understand the Request

Read the user's entire request carefully.

Identify:

- What behavior must be added, modified, or fixed?
- Which screen, feature, component, or business process is affected?
- What should happen when the operation succeeds?
- What should happen when it fails?
- Which user roles and permissions are involved?
- Are there any validation, data consistency, or security requirements?
- What existing behavior must remain unchanged?

Convert the request into observable acceptance criteria.

Do not implement based on assumptions when an important requirement is unclear.

Ask a concise clarification only when the missing information materially affects the implementation.

### Phase 2 — Locate Relevant Code

Search the existing project for all code related to the request.

Inspect relevant files, which may include:

**Android Java**
- Activities.
- Fragments.
- Adapters and ViewHolders.
- Models and data classes.
- Repositories and data sources.
- ViewModels, if the project uses them.
- Utility classes.
- Authentication and session handling.
- Navigation and event handlers.

**Android XML**
- Screen layouts.
- RecyclerView item layouts.
- Dialog layouts.
- Menus.
- Drawable resources.
- Colors, dimensions, styles, and themes.
- Strings and other values resources.

**Firebase and backend**
- Firestore collections and document structures.
- Firebase access and repository code.
- Cloud Functions.
- Firestore Security Rules.
- Storage Rules.
- Firebase configuration and indexes.

Search for references, callers, dependencies, and other screens that may be affected.

Do not modify a file merely because its name looks relevant. Confirm that its implementation actually participates in the requested behavior.

### Phase 3 — Read and Understand Before Editing

Read the relevant code before making changes.

Trace the complete execution path where applicable:

**User interaction → UI event → Java logic → Repository/Data Source → Firebase or local persistence → Result handling → UI update.**

For example, when fixing a product update issue, inspect:

- The edit screen.
- The input fields and validation.
- The save button's event handler.
- The Java method responsible for updating data.
- The Firebase write operation.
- The result/error callbacks.
- The product list or detail screen that displays the updated data.

Understand how the current implementation works and identify the actual root cause.

Check whether the issue originates from:
- Incorrect UI behavior.
- Incorrect event handling.
- Incorrect data mapping.
- Incorrect Firebase queries or writes.
- Invalid assumptions about document fields.
- Missing validation.
- Incorrect asynchronous handling.
- Permission or Security Rules failures.
- Incorrect navigation or lifecycle handling.
- Other related causes.

Do not edit blindly.

### Phase 4 — Establish the Modification Plan

Before editing, determine:

1. The root cause or missing behavior.
2. Which files need to be modified.
3. Whether new files or resources are necessary.
4. Whether related callers or dependent components need updates.
5. Whether the change affects Firebase data, rules, indexes, or Cloud Functions.
6. Which checks will be used to verify the result.

Choose the smallest coherent implementation that fully satisfies the request.

Avoid:
- Unnecessary file modifications.
- Duplicate methods or duplicated business logic.
- Unrelated refactoring.
- Unnecessary dependencies.
- Replacing existing implementations without understanding them.
- Removing existing functionality that the user did not ask to remove.

### Phase 5 — Modify the Code

Implement the requested changes in the appropriate existing files.

Requirements:

- Follow the project's current naming conventions and coding style.
- Reuse existing components, methods, utilities, and resources when appropriate.
- Keep responsibilities in the appropriate layer.
- Maintain compatibility with the existing Gradle and dependency configuration.
- Handle loading, success, empty, and error states where applicable.
- Handle asynchronous operations and lifecycle correctly.
- Avoid duplicate requests and duplicate database records.
- Validate input before performing operations.
- Handle failures without leaving the application in an inconsistent state.
- Preserve existing behavior outside the requested scope.

For changes involving multiple related files, ensure that their interfaces, method signatures, data structures, and responsibilities remain consistent.

Do not leave incomplete implementations, placeholder logic, or unimplemented methods while reporting the task as complete.

---

## 4. Verification Is Mandatory

After modifying the code, immediately verify the changes.

Do not assume that code is correct merely because there are no visible syntax errors.

### 4.1. Code-level inspection

Review every modified file.

Check for:
- Syntax errors.
- Incorrect imports.
- Missing references.
- Incorrect method signatures.
- Type mismatches.
- Null handling problems.
- Incorrect resource IDs.
- Incorrect XML attributes.
- Inconsistent data fields.
- Incorrect asynchronous callbacks.
- Unhandled exceptions.
- Potential memory leaks or lifecycle issues.
- Duplicate logic.
- Unintended changes to existing behavior.

Check the interactions between modified files, not only each file individually.

### 4.2. Build and automated checks

Inspect the project's actual Gradle configuration and available tasks.

Run relevant checks supported by the repository, such as:

- Android compilation.
- Relevant unit tests.
- Instrumentation tests when available.
- Android Lint when relevant.
- Cloud Functions build and tests when backend code is modified.
- Firebase Emulator tests when Rules or Firebase behavior is modified.

Use actual available tasks and commands. Do not invent test tasks or assume that a particular test framework is installed.

For Android tasks, use Java/XML-compatible build and test commands.

Do not change Gradle versions, Android Gradle Plugin versions, SDK versions, or dependencies simply to make a check pass unless the change is necessary and justified.

If a check fails, inspect the actual failure output and identify its cause.

### 4.3. Functional verification

Evaluate the implementation against every acceptance criterion from Phase 1.

Verify both expected behavior and important failure cases.

Examples:

- Valid input should work.
- Invalid input should be rejected appropriately.
- Unauthorized users should not perform restricted operations.
- Failed network operations should not incorrectly display success.
- Repeated actions should not create duplicate records.
- Existing screens should still display the correct data.
- Navigation should lead to the correct destination.
- UI state should reflect the actual operation result.

For UI changes, verify the relevant XML and Java behavior together.

For Firebase changes, verify both client behavior and server-side authorization or data handling where applicable.

Do not claim that a feature works in a real Firebase environment if it was only checked through static code inspection or local compilation.

### 4.4. Regression verification

Check whether the modifications have affected:

- Other screens using the same component.
- Other methods calling the modified method.
- Shared models or data structures.
- Navigation flows.
- Existing Firebase queries and writes.
- User permissions.
- Related business processes.

Fix any regression caused by the implementation before considering the task complete.

---

## 5. Mandatory Fix-and-Verify Loop

This is the core requirement of this Skill.

After the first verification, evaluate the result.

### Case A — All acceptance criteria pass

If:
- The requested behavior is implemented.
- Relevant checks pass.
- No unresolved regression is found.
- The implementation meets the user's requirements.

Then proceed to the final report.

### Case B — Errors or incomplete requirements remain

If any of the following occurs:
- Compilation or build errors.
- Test failures.
- XML or resource errors.
- Incorrect runtime behavior.
- Incorrect Firebase data handling.
- Permission or security issues.
- Missing functionality.
- UI behavior that differs from the request.
- Regression in existing features.
- Any acceptance criterion that has not been satisfied.

You MUST return to the modification stage.

Follow this loop:

1. Read the error output or failed test.
2. Identify the exact cause.
3. Revisit the relevant source code and its dependencies.
4. Determine the necessary correction.
5. Modify the code.
6. Run the relevant verification again.
7. Re-evaluate all affected acceptance criteria.
8. Repeat if any issue remains.

Do not simply rerun the same failed command without changing or correcting the underlying problem.

Do not suppress errors, remove failing tests, weaken assertions, or skip checks merely to obtain a successful result.

Do not claim completion while known implementation defects remain.

### Case C — A concrete blocker prevents completion

Examples:
- Required Firebase credentials or configuration are unavailable.
- The necessary service cannot be accessed.
- A required external dependency is unavailable.
- The project has a pre-existing build failure that prevents meaningful verification.
- The requested behavior depends on an unresolved product or business decision.

In this case:

1. Complete all work that can safely be performed.
2. Identify the exact blocker.
3. Explain which acceptance criteria remain unverified or incomplete.
4. Report the error or missing requirement precisely.
5. Do not pretend the task has passed verification.

Do not enter an endless retry loop when the same external blocker cannot be resolved by code changes.

---

## 6. ShareBox Business Rules

All implementations must preserve the established ShareBox business rules.

### 6.1. Conversation and Box Chat

- Users can open Box Chat from a product detail screen before creating an official transaction.
- A Conversation initially has `transactionId = null`.
- The system should reuse the existing Conversation between the same participants for the same product.
- When both parties agree, the Requester creates a Transaction from the existing Conversation.
- The Transaction must be linked to that Conversation.
- Do not create duplicate conversations during transaction creation.
- Only conversation participants can access its messages and attachments.

### 6.2. Transaction types

Supported transaction types:

- `SALE`: Buying and selling.
- `RENT`: Renting with a fee.
- `BORROW`: Borrowing without a rental fee.

Owner and Requester are roles within an individual transaction, not permanent account types.

Validate:
- User identity.
- Product ownership.
- Product availability.
- Transaction type.
- Rental or borrowing dates.
- Price and deposit.
- User permissions.
- Valid state transitions.

For RENT and BORROW, prevent overlapping reservations.

Concurrent booking operations must be handled safely through Firestore transactions or an appropriate trusted server-side equivalent.

A successfully completed SALE must prevent the product from being sold again.

### 6.3. Payment and deposits

ShareBox uses manual payment confirmation.

Supported payment methods:
- `CASH`
- `BANK_TRANSFER`

Important restrictions:

- ShareBox is not an electronic wallet.
- ShareBox does not hold users' money.
- ShareBox does not automatically verify bank transfers.
- QR codes and payment receipts sent by users are not proof of confirmed payment.
- The receiving party must manually verify the actual payment before confirming it.
- Deposit amounts must be tracked separately from rental fees and revenue.
- Do not automatically deduct deposits when there is a dispute.

### 6.4. Handover, return, and disputes

For handover:
- Owner confirms that the item has been handed over.
- Requester confirms that the item has been received.

For return:
- Requester confirms that the item has been returned.
- Owner confirms that the item has been received back.

Do not automatically complete a transaction before the required confirmations are present.

If the parties disagree, use an appropriate disputed or needs-resolution state.

Do not automatically complete disputed transactions or deduct deposits without the required authorization and confirmation.

### 6.5. Finance

Finance is a personal income and expense ledger, not a wallet.

It tracks confirmed financial events such as:
- Income.
- Expenses.
- Deposits held.
- Deposit payments.
- Deposit refunds.
- Deposit deductions.

Rules:
- Deposits must not be counted as revenue.
- Create financial records only after the corresponding financial event is confirmed.
- Use an idempotent event key or equivalent mechanism to prevent duplicate records during retries.
- Do not allow clients to arbitrarily create or modify trusted financial records.

### 6.6. Notification

Finance and Notification are mandatory MVP features.

Notifications should correctly reflect relevant events, including:
- New messages.
- Transaction requests.
- Transaction acceptance or rejection.
- Payment confirmation.
- Handover and return updates.
- Relevant transaction status changes.

Ensure that notifications reference the correct user and related resource.

---

## 7. Security Requirements

Security must be considered whenever a change affects authentication, authorization, data access, file uploads, or business operations.

- Firebase Authentication manages user authentication.
- Never store user passwords in Firestore.
- Users may only update their own permitted profile fields.
- Product owners may only modify products they own and only permitted fields.
- Only conversation participants can access conversation messages and attachments.
- Sensitive Transaction, Payment, and Finance operations must be protected by trusted Cloud Functions and appropriate Security Rules.
- Do not trust client-provided prices, totals, roles, ownership, or transaction states.
- Admin permissions must be server-controlled.
- Storage Rules must restrict file access, file types, and file sizes as appropriate.
- Never expose service account credentials, private API keys, or secrets in Android code or logs.
- Do not log passwords, authentication tokens, or sensitive financial information.

When changing Security Rules or Cloud Functions, verify both authorized and unauthorized access paths.

Do not weaken security rules to make the client implementation appear functional.

---

## 8. Scope and Change Safety

Before making modifications:

- Inspect the current Git status and relevant diffs.
- Preserve the user's uncommitted changes.
- Do not overwrite unrelated work.
- Do not use destructive Git commands.
- Do not delete resources or files without confirming they are unnecessary.
- Do not modify unrelated features.
- Do not make production database changes without explicit authorization.

Do not:
- Deploy Firebase Functions or Rules to production without explicit approval.
- Perform production migrations without explicit approval.
- Publish an APK or release build without explicit approval.
- Delete user data or production resources without explicit approval.

If a broader architectural change appears necessary, explain why and obtain approval before proceeding.

---

## 9. Final Completion Criteria

Before reporting completion, confirm:

- [ ] The original request has been understood.
- [ ] All relevant source files have been located and read.
- [ ] The actual implementation path has been understood.
- [ ] The root cause or missing behavior has been identified.
- [ ] The necessary code changes have been implemented.
- [ ] Related callers and dependencies have been checked.
- [ ] Relevant build and test commands have been executed.
- [ ] Errors found during verification have been corrected where possible.
- [ ] The fix-and-verify cycle has been repeated when necessary.
- [ ] The implementation has been evaluated against every acceptance criterion.
- [ ] No known regression caused by the changes remains.
- [ ] Any remaining blocker or unverified behavior has been disclosed.

If a criterion cannot be verified, explicitly state that fact rather than marking it as passed.

---

## 10. Final Report

After implementation and verification, provide a concise but informative report.

Use this structure:

### 1. Result
- Completed, partially completed, or blocked.
- Briefly describe the implemented behavior.

### 2. Root Cause
- Explain the original problem or missing implementation.
- If this was a new feature, describe the relevant implementation gap.

### 3. Files Changed
- List files created, modified, or deleted.
- Briefly explain each change.

### 4. Verification Results
- List the exact commands executed.
- State which builds, tests, lint checks, or functional checks passed or failed.
- Never claim a check passed if it was not actually executed successfully.

### 5. Fix-and-Verify Iterations
- Briefly describe any errors discovered after the initial modification.
- Explain what was corrected and which checks were rerun.

### 6. Remaining Issues
- List unresolved errors, limitations, blockers, or unverified behavior.
- If none remain, state that no known issues were found within the verified scope.

Be transparent and precise. A successful build alone does not prove that the requested functionality is correct.

---

## Final Principle

**Find the relevant code. Read it. Understand it. Modify it. Verify it. If something is still wrong, go back and modify it again. Repeat until the user's requirements are satisfied or a concrete blocker is identified.**

Never stop at the first implementation attempt when verification shows that more work is needed.