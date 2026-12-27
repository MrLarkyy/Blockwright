plugins {
    id("blockwright.kotlin-serialization")
}

tasks.test {
    // The child process tests need a parent that carries both secrets, to prove a started process does not.
    environment("VELOCITY_FORWARDING_SECRET", "test-only")
    environment("PAPER_VELOCITY_SECRET", "test-only")
}
