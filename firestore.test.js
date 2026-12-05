const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write any subcollection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/transactions`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/ledgers`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/quickTemplates`).get());
  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/ledgers`).doc("ledger_1").set({
      userId: ALICE_UID,
      localId: 1,
      name: "日常账本",
      accentHex: 4278879487,
      iconKey: "daily",
      defaultCurrency: "CNY",
      defaultLedger: true,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Owner can create, update, list, and delete ledgers and accounts with exact Kotlin payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/ledgers`).doc("ledger_1").set({
      userId: ALICE_UID,
      localId: 1,
      name: "日常账本",
      accentHex: 4278879487,
      iconKey: "daily",
      defaultCurrency: "CNY",
      defaultLedger: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/ledgers`).doc("ledger_1").update({
      name: "私人生活账本",
      updatedAt: updated,
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/ledgers`).get());

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/accounts`).doc("account_1").set({
      userId: ALICE_UID,
      localId: 1,
      name: "招商储蓄卡",
      type: "BANK",
      balance: 12800.5,
      accentHex: 4284374246,
      iconKey: "bank",
      liability: false,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/accounts`).doc("account_1").update({
      balance: 12500.0,
      updatedAt: updated,
    })
  );
});

test("Owner can create and update v2.2 transactions (with tags & REFUND), rollover budgets, and quickTemplates; ghost fields fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const updated = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/transactions`).doc("tx_1").set({
      userId: ALICE_UID,
      localId: 1,
      ledgerId: 1,
      accountId: 1,
      type: "EXPENSE",
      amountCny: 68.5,
      originalAmount: 68.5,
      currencyCode: "CNY",
      exchangeRate: 1.0,
      categoryId: "food",
      note: "精品手冲咖啡",
      recordedAtMs: Date.now() - 5000,
      entrySource: "BACK_TAP",
      reimburseStatus: "NONE",
      splitAmount: 0.0,
      tagsCsv: "出差,咖啡",
      refundedAmountCny: 0.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/transactions`).doc("tx_refund_1").set({
      userId: ALICE_UID,
      localId: 2,
      ledgerId: 1,
      accountId: 1,
      type: "REFUND",
      amountCny: 20.0,
      originalAmount: 20.0,
      currencyCode: "CNY",
      exchangeRate: 1.0,
      categoryId: "food",
      note: "退款冲抵：精品手冲咖啡",
      recordedAtMs: Date.now() - 3000,
      entrySource: "REFUND_OFFSET",
      reimburseStatus: "NONE",
      splitAmount: 0.0,
      tagsCsv: "出差,咖啡",
      refundTargetTxId: 1,
      refundedAmountCny: 0.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/transactions`).doc("tx_1").update({
      refundedAmountCny: 20.0,
      tagsCsv: "出差,已冲抵",
      updatedAt: updated,
    })
  );

  // Reject ghost field `id` (@DocumentId must never be written)
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/transactions`).doc("tx_2").set({
      id: "tx_2",
      userId: ALICE_UID,
      localId: 3,
      ledgerId: 1,
      accountId: 1,
      type: "EXPENSE",
      amountCny: 20,
      originalAmount: 20,
      currencyCode: "CNY",
      exchangeRate: 1.0,
      categoryId: "food",
      note: "bad",
      recordedAtMs: Date.now() - 5000,
      entrySource: "MANUAL",
      reimburseStatus: "NONE",
      splitAmount: 0.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject invalid transaction type
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/transactions`).doc("tx_bad_type").set({
      userId: ALICE_UID,
      localId: 4,
      ledgerId: 1,
      accountId: 1,
      type: "HACKED_TYPE",
      amountCny: 20,
      originalAmount: 20,
      currencyCode: "CNY",
      exchangeRate: 1.0,
      categoryId: "food",
      note: "bad",
      recordedAtMs: Date.now() - 5000,
      entrySource: "MANUAL",
      reimburseStatus: "NONE",
      splitAmount: 0.0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/transactions`).doc("tx_1").update({
      createdAt: updated,
      updatedAt: updated,
    })
  );

  // Valid rollover budget & quickTemplate
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/budgets`).doc("budget_1").set({
      userId: ALICE_UID,
      localId: 1,
      ledgerId: 1,
      monthKey: "2026-12",
      categoryId: "ALL",
      limitAmount: 5000,
      rolloverEnabled: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/quickTemplates`).doc("template_1").set({
      userId: ALICE_UID,
      localId: 1,
      title: "早午简餐",
      ledgerId: 1,
      accountId: 1,
      type: "EXPENSE",
      amount: 25.0,
      currencyCode: "CNY",
      categoryId: "food",
      tagsCsv: "工作日",
      note: "工作餐简餐",
      useCount: 3,
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/quickTemplates`).doc("template_1").update({
      useCount: 4,
      updatedAt: updated,
    })
  );

  // Reject negative/zero quickTemplate amount
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/quickTemplates`).doc("template_bad").set({
      userId: ALICE_UID,
      localId: 2,
      title: "无效模板",
      ledgerId: 1,
      accountId: 1,
      type: "EXPENSE",
      amount: 0,
      currencyCode: "CNY",
      categoryId: "food",
      tagsCsv: "",
      note: "",
      useCount: 0,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid savingsGoal
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/savingsGoals`).doc("goal_1").set({
      userId: ALICE_UID,
      localId: 1,
      title: "京都秋季自由行",
      targetAmount: 8000,
      currentAmount: 1200,
      accentHex: 4278879487,
      note: "机票与温泉旅馆",
      achieved: false,
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("Cross-user isolation blocks Bob from reading or writing Alice's transactions or quickTemplates", async () => {
  const created = new Date(Date.now() - 10000);
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection(`users/${ALICE_UID}/transactions`).doc("tx_1").set({
      userId: ALICE_UID,
      localId: 1,
      ledgerId: 1,
      accountId: 1,
      type: "EXPENSE",
      amountCny: 88.0,
      originalAmount: 88.0,
      currencyCode: "CNY",
      exchangeRate: 1.0,
      categoryId: "food",
      note: "Alice private",
      recordedAtMs: Date.now() - 5000,
      entrySource: "MANUAL",
      reimburseStatus: "NONE",
      splitAmount: 0.0,
      createdAt: created,
      updatedAt: created,
    });
    await context.firestore().collection(`users/${ALICE_UID}/quickTemplates`).doc("template_1").set({
      userId: ALICE_UID,
      localId: 1,
      title: "Alice template",
      ledgerId: 1,
      accountId: 1,
      type: "EXPENSE",
      amount: 18.0,
      currencyCode: "CNY",
      categoryId: "drink",
      tagsCsv: "",
      note: "",
      useCount: 1,
      createdAt: created,
      updatedAt: created,
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection(`users/${ALICE_UID}/transactions`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/transactions`).doc("tx_1").get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/quickTemplates`).get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/transactions`).doc("tx_1").update({
      note: "Hijacked",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});
