const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_transport_01";
const BOB_UID = "bob_other_02";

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

function nowPast(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

test("Unauthenticated users are blocked from all KhataBill collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("invoices").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("inventory").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("parties").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("stock_movements").get());
});

test("BusinessProfile: owner create, partial update, cross-user denial, and shadow field rejection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = nowPast(10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      companyName: "SHREE BALAJI TRANSPORT COMPANY",
      address: "Near The Raghuvanshi School, Amai Road, Saimala-Amai, Kotputli",
      city: "Kotputli",
      state: "Rajasthan",
      email: "surendragurjar040@gmail.com",
      gstin: "08CEIPG4831F1ZM",
      mobile: "9772123800",
      bankName: "ICICI BANK, KOTPUTLI",
      accountNo: "065205500614",
      ifscCode: "ICIC0000652",
      panNo: "CEIPG4831F",
      declaration: "We declare that this invoice shows the actual price of the goods described and that all particulars are true and correct.",
      signatoryName: "Authorised Signatory",
      invoicePrefix: "",
      nextInvoiceNumber: 1535,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Partial invoice counter increment succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      nextInvoiceNumber: 1536,
      updatedAt: nowPast(1000),
    })
  );

  // Reject ghost field injection
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: nowPast(1000),
    })
  );

  // Reject immutable createdAt mutation
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: nowPast(500),
      updatedAt: nowPast(500),
    })
  );

  // Cross-user PII read/write denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      companyName: "Hijacked",
      updatedAt: nowPast(1000),
    })
  );
});

test("InventoryItem: owner CRUD, stock update, future timestamp & cross-user denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = nowPast(10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("inventory").doc("item_grit_20mm").set({
      userId: ALICE_UID,
      name: "20mm Grit",
      hsnSac: "251710",
      unit: "TON",
      currentStock: 120.5,
      minStockAlert: 25.0,
      saleRate: 730.0,
      purchaseRate: 620.0,
      gstRate: 5.0,
      category: "Aggregates",
      description: "Crushed stone aggregate",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Stock update action succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("inventory").doc("item_grit_20mm").update({
      currentStock: 76.505,
      updatedAt: nowPast(1000),
    })
  );

  // Owner list query succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("inventory").get());

  // Reject future timestamp
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("inventory").doc("item_future").set({
      userId: ALICE_UID,
      name: "Future Item",
      unit: "TON",
      currentStock: 10,
      saleRate: 500,
      gstRate: 5,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject @DocumentId 'id' inside body
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("inventory").doc("item_bad_id").set({
      id: "item_bad_id",
      userId: ALICE_UID,
      name: "Bad ID Item",
      unit: "TON",
      currentStock: 10,
      saleRate: 500,
      gstRate: 5,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user list/read denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("inventory").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("inventory").doc("item_grit_20mm").get());
});

test("Invoice: full GST Tax Invoice create, payment status update, list, and delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = nowPast(10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("invoices").doc("inv_1534").set({
      userId: ALICE_UID,
      invoiceNumber: "1534",
      invoiceDate: "01/10/2026",
      billType: "SALE",
      paymentStatus: "UNPAID",
      paymentMode: "Credit",
      source: "MANUAL",
      ewayBillNumber: "",
      deliveryNote: "",
      vehicleNumber: "RJ32GD0192",
      buyerName: "Rajeev Prakash Singh",
      buyerAddress: "00, HISAMPUR, LINE BAZAR JAUNPUR",
      buyerCityPin: "JAUNPUR, UTTAR PRADESH - 222002",
      buyerGstin: "09CKOPS7953J1Z3",
      buyerState: "UTTAR PRADESH",
      buyerMobile: "9198326800",
      consigneeName: "Technocraft Ventures Limited, Kotputli",
      consigneeAddress: "Kotputli",
      consigneeState: "Rajasthan",
      buyerOrderNo: "",
      buyerOrderDate: "",
      dispatchDocNo: "",
      deliveryNoteDate: "",
      dispatchedThrough: "",
      destination: "",
      termsOfDelivery: "",
      taxType: "IGST",
      items: [
        {
          inventoryItemId: "item_grit_20mm",
          description: "20mm Grit",
          hsnSac: "251710",
          quantity: 43.995,
          rate: 730.0,
          unit: "TON",
          gstRate: 5.0,
          taxableAmount: 32116.35,
          taxAmount: 1605.82,
          lineTotal: 33722.17,
        },
      ],
      totalQty: 43.995,
      taxableValue: 32116.35,
      igstAmount: 1605.82,
      cgstAmount: 0.0,
      sgstAmount: 0.0,
      totalTax: 1605.82,
      roundOff: -0.17,
      grandTotal: 33722.0,
      amountInWords: "Indian Rupees Thirty Three Thousand Seven Hundred Twenty Two Only",
      stockUpdated: true,
      notes: "",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Payment status update action succeeds
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("invoices").doc("inv_1534").update({
      paymentStatus: "PAID",
      paymentMode: "NEFT",
      updatedAt: nowPast(1000),
    })
  );

  // Owner list succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("invoices").get());

  // Invalid billType rejected
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("invoices").doc("inv_1534").update({
      billType: "INVALID_TYPE",
      updatedAt: nowPast(500),
    })
  );

  // Cross-user read/delete rejected
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("invoices").doc("inv_1534").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("invoices").doc("inv_1534").delete());

  // Owner delete succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("invoices").doc("inv_1534").delete());
});

test("Party and StockMovement: owner create/list succeed; stock movements are immutable; cross-user blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = nowPast(10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("parties").doc("party_1").set({
      userId: ALICE_UID,
      name: "Rajeev Prakash Singh",
      partyType: "BUYER",
      address: "00, HISAMPUR, LINE BAZAR JAUNPUR",
      cityPin: "JAUNPUR, UTTAR PRADESH - 222002",
      state: "Uttar Pradesh",
      gstin: "09CKOPS7953J1Z3",
      mobile: "9198326800",
      consigneeName: "Technocraft Ventures Limited, Kotputli",
      consigneeAddress: "Kotputli",
      consigneeState: "Rajasthan",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("stock_movements").doc("mov_1").set({
      userId: ALICE_UID,
      itemId: "item_grit_20mm",
      itemName: "20mm Grit",
      hsnSac: "251710",
      unit: "TON",
      movementType: "SALE_OUT",
      quantityDelta: -43.995,
      balanceAfter: 76.505,
      referenceInvoiceId: "inv_1534",
      referenceInvoiceNo: "1534",
      partyName: "Rajeev Prakash Singh",
      note: "Auto-deducted for Sale Invoice #1534",
      createdAt: created,
    })
  );

  // Stock movement update must fail (immutable audit log)
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("stock_movements").doc("mov_1").update({
      quantityDelta: 0,
    })
  );

  // Owner list succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("parties").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("stock_movements").get());

  // Cross-user blocked
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("parties").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("stock_movements").get());
});

test("ShippingAddresses and Vehicles: owner CRUD succeeds; cross-user and unauthenticated blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const created = nowPast(10000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("shipping_addresses").doc("ship_1").set({
      userId: ALICE_UID,
      name: "Technocraft Ventures Limited",
      address: "Kotputli Site",
      state: "Rajasthan",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("shipping_addresses").doc("ship_1").update({
      address: "NH-48, Kotputli Site",
      updatedAt: nowPast(1000),
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_1").set({
      userId: ALICE_UID,
      vehicleNumber: "RJ32GD0192",
      driverOrNote: "12 Wheeler Dumper",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_1").update({
      driverOrNote: "Ramesh Driver",
      updatedAt: nowPast(1000),
    })
  );

  // Owner list & delete succeed
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("shipping_addresses").get());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("vehicles").get());

  // Cross-user and unauthenticated blocked
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("shipping_addresses").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_1").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_1").delete());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("vehicles").get());

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("shipping_addresses").doc("ship_1").delete());
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("vehicles").doc("veh_1").delete());
});

test("SubscriptionPlanConfig: only verified App Admin can update fees & PhonePe setup; regular users can read only", async () => {
  const adminDb = testEnv.authenticatedContext("admin_uid_01", {
    email: "gurjarrajesh490@gmail.com",
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = nowPast(2000);

  const validConfig = {
    singleUserMonthlyFee: 199,
    multiUserMonthlyFee: 499,
    extraUserMonthlyFee: 99,
    multiUserIncludedSeats: 5,
    freeTrialDays: 3,
    billingCycleDays: 30,
    paymentModeLabel: "PhonePe AutoPay (Monthly)",
    phonePePayeeUpiId: "khatabill@ybl",
    phonePePayeeName: "KhataBill",
    phonePeMandateUrl: "https://mercury.phonepe.com/transact/autopay",
    supportMobile: "9772123800",
    updatedAt: ts,
  };

  // Non-admin cannot write global fees
  await assertFails(aliceDb.collection("app_settings").doc("subscription_config").set(validConfig));
  // Unauthenticated cannot read
  await assertFails(unauthDb.collection("app_settings").doc("subscription_config").get());

  // Non-HTTPS mandate URL rejected even for admin
  await assertFails(
    adminDb.collection("app_settings").doc("subscription_config").set({
      ...validConfig,
      phonePeMandateUrl: "javascript:alert(1)",
    })
  );

  // Admin write succeeds, regular authenticated user read succeeds
  await assertSucceeds(adminDb.collection("app_settings").doc("subscription_config").set(validConfig));
  await assertSucceeds(aliceDb.collection("app_settings").doc("subscription_config").get());
});

test("Multi-user team access & workspace_links: invited verified member can access workspace; strangers blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const staffDb = testEnv.authenticatedContext("staff_uid_01", {
    email: "staff.billing@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const created = nowPast(10000);

  // Owner creates profile with staff email in memberEmails
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      companyName: "SHREE BALAJI TRANSPORT",
      state: "Rajasthan",
      nextInvoiceNumber: 1001,
      accountMode: "MULTI_USER",
      subscriptionStatus: "TRIAL",
      trialStartMillis: Date.now() - 10000,
      trialEndMillis: Date.now() + 3 * 86400000,
      memberEmails: ["staff.billing@example.com"],
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owner adds team member + checks non-existent deterministic workspace_links/{ownerUid}_{email} before creating (exact Kotlin saveTeamMember flow)
  const linkId = `${ALICE_UID}_staff_billing_example_com`;
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("team_members").doc("mem_1").set({
      userId: ALICE_UID,
      name: "Ramesh Accountant",
      email: "staff.billing@example.com",
      mobile: "9876543210",
      role: "BILLING_STAFF",
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );
  // Pre-create existence check on non-existent owner-prefixed link doc MUST succeed for owner and FAIL for strangers
  await assertSucceeds(aliceDb.collection("workspace_links").doc(linkId).get());
  await assertFails(bobDb.collection("workspace_links").doc(linkId).get());

  await assertSucceeds(
    aliceDb.collection("workspace_links").doc(linkId).set({
      ownerUid: ALICE_UID,
      ownerCompanyName: "SHREE BALAJI TRANSPORT",
      ownerEmail: "alice@example.com",
      memberEmail: "staff.billing@example.com",
      memberName: "Ramesh Accountant",
      role: "BILLING_STAFF",
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Subsequent get + partial update on existing workspace link succeeds for owner
  await assertSucceeds(aliceDb.collection("workspace_links").doc(linkId).get());
  await assertSucceeds(
    aliceDb.collection("workspace_links").doc(linkId).update({
      ownerCompanyName: "SHREE BALAJI TRANSPORT",
      ownerEmail: "alice@example.com",
      memberName: "Ramesh Senior Accountant",
      role: "MANAGER",
      active: true,
      updatedAt: nowPast(500),
    })
  );

  // Staff can discover shared workspace via scoped query and read ALL owner business collections
  await assertSucceeds(
    staffDb.collection("workspace_links").where("memberEmail", "==", "staff.billing@example.com").get()
  );
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).get());
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).collection("invoices").get());
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).collection("inventory").get());
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).collection("parties").get());
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).collection("stock_movements").get());
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).collection("expenses").get());
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).collection("party_payments").get());
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).collection("shipping_addresses").get());
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).collection("vehicles").get());
  await assertSucceeds(staffDb.collection("users").doc(ALICE_UID).collection("team_members").get());
  await assertSucceeds(
    staffDb.collection("users").doc(ALICE_UID).update({
      nextInvoiceNumber: 1002,
      updatedAt: nowPast(400),
    })
  );
  await assertSucceeds(
    staffDb.collection("users").doc(ALICE_UID).collection("parties").doc("party_staff_1").set({
      userId: ALICE_UID,
      name: "New Client By Staff",
      partyType: "BUYER",
      state: "Rajasthan",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Staff CANNOT edit owner's business profile companyName or add team members
  await assertFails(
    staffDb.collection("users").doc(ALICE_UID).update({
      companyName: "Hijacked By Staff",
      updatedAt: nowPast(1000),
    })
  );
  await assertFails(
    staffDb.collection("users").doc(ALICE_UID).collection("team_members").doc("mem_evil").set({
      userId: ALICE_UID,
      name: "Evil",
      email: "evil@example.com",
      role: "MANAGER",
      active: true,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Uninvited Bob is blocked from workspace and workspace_links
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("parties").get());
  await assertFails(bobDb.collection("workspace_links").doc(linkId).get());
});

test("Subscription anti-tamper & PhonePe mandate approvals: users cannot self-activate; admin approves monthly cycle", async () => {
  const adminDb = testEnv.authenticatedContext("admin_uid_01", {
    email: "gurjarrajesh490@gmail.com",
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const created = nowPast(10000);
  const trialStart = Date.now() - 86400000;
  const trialEnd = trialStart + 3 * 86400000;

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      companyName: "Alice Traders",
      state: "Rajasthan",
      nextInvoiceNumber: 1001,
      accountMode: "SINGLE_USER",
      subscriptionStatus: "TRIAL",
      trialStartMillis: trialStart,
      trialEndMillis: trialEnd,
      subscriptionExpiresMillis: 0,
      autoPayEnabled: false,
      paymentMode: "PHONEPE_AUTOPAY",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Alice CANNOT self-activate ACTIVE or extend her own trialEndMillis
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      subscriptionStatus: "ACTIVE",
      updatedAt: nowPast(1000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      trialEndMillis: trialEnd + 30 * 86400000,
      updatedAt: nowPast(1000),
    })
  );

  // Alice submits a PENDING PhonePe mandate request
  await assertSucceeds(
    aliceDb.collection("subscription_requests").doc("req_1").set({
      userId: ALICE_UID,
      userEmail: "alice@example.com",
      companyName: "Alice Traders",
      accountMode: "SINGLE_USER",
      teamUserCount: 1,
      monthlyAmount: 199,
      paymentMode: "PHONEPE_AUTOPAY",
      phonePeUpiId: "alice@ybl",
      mandateReferenceId: "UTR1234567890",
      status: "PENDING",
      billingCycleDays: 30,
      createdAt: created,
      updatedAt: created,
    })
  );

  // Bob cannot view Alice's mandate request, and Alice cannot self-approve it
  await assertFails(bobDb.collection("subscription_requests").doc("req_1").get());
  await assertFails(
    aliceDb.collection("subscription_requests").doc("req_1").update({
      status: "APPROVED",
      updatedAt: nowPast(500),
    })
  );

  // Admin approves request and activates Alice's 30-day monthly cycle
  await assertSucceeds(
    adminDb.collection("subscription_requests").doc("req_1").update({
      status: "APPROVED",
      updatedAt: nowPast(500),
    })
  );
  await assertSucceeds(
    adminDb.collection("users").doc(ALICE_UID).update({
      subscriptionStatus: "ACTIVE",
      subscriptionExpiresMillis: Date.now() + 30 * 86400000,
      autoPayEnabled: true,
      mandateReferenceId: "UTR1234567890",
      accountMode: "SINGLE_USER",
      updatedAt: nowPast(500),
    })
  );
});

test("app_config/subscription_settings: ONLY gurjarrajesh490@gmail.com can write; all signed-in users can read", async () => {
  const adminDb = testEnv.authenticatedContext("admin_uid_01", {
    email: "gurjarrajesh490@gmail.com",
    email_verified: true,
  }).firestore();
  const unverifiedAdminDb = testEnv.authenticatedContext("admin_unverified_01", {
    email: "gurjarrajesh490@gmail.com",
    email_verified: false,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = nowPast(2000);

  const validSettings = {
    offerBannerEnabled: true,
    offerTitle: "Diwali Dhamaka Sale",
    discountBadgeText: "Special Offer - Extra 15% Off",
    offerExpiryDate: "31/12/2026",
    activeOfferMode: "offer",
    activeOfferId: "offer",
    planOfferModes: {
      user_1_monthly: "standard",
      user_2_monthly: "offer",
      user_4_monthly: "offer",
      user_5_yearly: "offer",
    },
    tier1Enabled: true,
    tier2Enabled: true,
    tier3Enabled: true,
    tier4Enabled: true,
    tier5Enabled: true,
    updatedAt: ts,
  };

  // Unauthenticated cannot read or write
  await assertFails(unauthDb.collection("app_config").doc("subscription_settings").get());
  await assertFails(unauthDb.collection("app_config").doc("subscription_settings").set(validSettings));

  // Regular user & unverified admin cannot write
  await assertFails(aliceDb.collection("app_config").doc("subscription_settings").set(validSettings));
  await assertFails(unverifiedAdminDb.collection("app_config").doc("subscription_settings").set(validSettings));

  // Invalid activeOfferMode rejected even for verified admin
  await assertFails(
    adminDb.collection("app_config").doc("subscription_settings").set({
      ...validSettings,
      activeOfferMode: "hacked_mode",
    })
  );

  // Verified Admin can create and update app_config/subscription_settings
  await assertSucceeds(adminDb.collection("app_config").doc("subscription_settings").set(validSettings));
  await assertSucceeds(
    adminDb.collection("app_config").doc("subscription_settings").update({
      offerBannerEnabled: false,
      tier3Enabled: false,
      updatedAt: nowPast(500),
    })
  );

  // All signed-in users can read app_config/subscription_settings, but cannot list or delete
  await assertSucceeds(aliceDb.collection("app_config").doc("subscription_settings").get());
  await assertFails(aliceDb.collection("app_config").get());
  await assertFails(adminDb.collection("app_config").doc("subscription_settings").delete());
});

test("Users Directory & Firm Details Sync: ONLY Admin can list users; owners sync firmName, mobileNumber, currentPlan & planStatus", async () => {
  const adminDb = testEnv.authenticatedContext("admin_uid_01", {
    email: "gurjarrajesh490@gmail.com",
    email_verified: true,
  }).firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID, {
    email: "alice@example.com",
    email_verified: true,
  }).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID, {
    email: "bob@example.com",
    email_verified: true,
  }).firestore();
  const created = nowPast(10000);

  // Alice creates her synced profile with firmName, +91 mobileNumber, currentPlan, planStatus, lastActive
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      uid: ALICE_UID,
      email: "alice@example.com",
      displayName: "Alice Sharma",
      companyName: "Sharma Stone Suppliers",
      firmName: "Sharma Stone Suppliers",
      mobile: "9876543210",
      mobileNumber: "+91 9876543210",
      state: "Rajasthan",
      nextInvoiceNumber: 1001,
      currentPlan: "user_2_monthly",
      planStatus: "active",
      createdAt: created,
      updatedAt: created,
      lastActive: created,
    })
  );

  // Alice updates firmName & plan via quick profile / billing sync (4 Users plan)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      firmName: "Sharma Grit & Transport",
      companyName: "Sharma Grit & Transport",
      mobileNumber: "+91 9829012345",
      currentPlan: "user_4_monthly",
      planStatus: "active",
      lastActive: nowPast(1000),
      updatedAt: nowPast(1000),
    })
  );

  // Reject invalid currentPlan or planStatus enum
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      currentPlan: "unlimited_free_hack",
      updatedAt: nowPast(500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      planStatus: "super_vip",
      updatedAt: nowPast(500),
    })
  );

  // Regular users CANNOT list all users (PII protection)
  await assertFails(aliceDb.collection("users").get());
  await assertFails(bobDb.collection("users").get());

  // Verified Admin CAN list users directory & get any user profile
  await assertSucceeds(adminDb.collection("users").get());
  await assertSucceeds(adminDb.collection("users").doc(ALICE_UID).get());
});

test("Expense: owner CRUD, category/paymentMode/amount validation, and cross-user denial", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = nowPast(10000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("expenses").get());

  // Valid create matching Kotlin KhataBillRepository.saveExpense (with optional gstInput & receiptRef)
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_01").set({
      userId: ALICE_UID,
      title: "Godown Monthly Rent",
      category: "RENT",
      amount: 18500.0,
      paymentMode: "UPI",
      date: "10/12/2026",
      gstInput: 1800.0,
      receiptRef: "RENT-DEC-2026",
      notes: "Paid to landlord",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_01").update({
      title: "Godown Rent - Dec",
      category: "RENT",
      amount: 19000.0,
      paymentMode: "BANK",
      date: "10/12/2026",
      gstInput: 1900.0,
      receiptRef: "NEFT-12345",
      notes: "NEFT ref 123",
      updatedAt: nowPast(1000),
    })
  );

  // Owner list succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("expenses").get());

  // Reject invalid category, zero/negative amount, or negative gstInput
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_bad_cat").set({
      userId: ALICE_UID,
      title: "Invalid",
      category: "PARTY_FUN",
      amount: 500,
      paymentMode: "CASH",
      date: "10/12/2026",
      gstInput: 0,
      receiptRef: "",
      notes: "",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_zero").set({
      userId: ALICE_UID,
      title: "Zero",
      category: "OTHER",
      amount: 0,
      paymentMode: "CASH",
      date: "10/12/2026",
      gstInput: 0,
      receiptRef: "",
      notes: "",
      createdAt: created,
      updatedAt: created,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_neg_gst").set({
      userId: ALICE_UID,
      title: "Negative GST",
      category: "OTHER",
      amount: 500,
      paymentMode: "CASH",
      date: "10/12/2026",
      gstInput: -50,
      receiptRef: "",
      notes: "",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user read/write denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("expenses").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_01").delete());

  // Owner delete succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("expenses").doc("exp_01").delete());
});

test("PartyLedgerPayment: owner CRUD for Khata udhaar payments, validation, and cross-user denial", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = nowPast(10000);

  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("party_payments").get());

  // Valid create matching Kotlin KhataBillRepository.savePartyLedgerPayment
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("party_payments").doc("pay_01").set({
      userId: ALICE_UID,
      partyName: "YASH BUILDERS",
      partyId: "party_yash",
      direction: "RECEIVED",
      amount: 15000.0,
      paymentMode: "UPI",
      date: "10/12/2026",
      referenceInvoiceId: "inv_1534",
      referenceInvoiceNo: "1534",
      notes: "Partial udhaar received",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("party_payments").get());

  // Reject invalid direction
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("party_payments").doc("pay_bad").set({
      userId: ALICE_UID,
      partyName: "YASH BUILDERS",
      partyId: "",
      direction: "BORROWED",
      amount: 500,
      paymentMode: "CASH",
      date: "10/12/2026",
      referenceInvoiceId: "",
      referenceInvoiceNo: "",
      notes: "",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Cross-user denied
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("party_payments").get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("party_payments").doc("pay_01").delete());

  // Owner delete succeeds
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("party_payments").doc("pay_01").delete());
});




