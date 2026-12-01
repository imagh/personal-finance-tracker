plugins {
    id("pft.kotlin-core")
}

dependencies {
    // Budget ids, audit and validation errors live in the ledger (plan BD1), so the ledger is part of
    // this module's public API.
    api(project(":core:ledger"))

    // The in-memory fakes and the audit matcher the ledger publishes for its dependants.
    testImplementation(testFixtures(project(":core:ledger")))
}
