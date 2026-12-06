package com.mikasa.ai.integrations

/** A capability entry; a catalog entry never executes arbitrary downloaded code. */
data class IntegrationDefinition(
    val id: String,
    val name: String,
    val category: String,
    val status: Status,
    val description: String,
    val requiresAccount: Boolean = true,
    val settingsRoute: Boolean = false
) {
    enum class Status { READY, SETUP, PLANNED }
}

object IntegrationCatalog {
    val definitions: List<IntegrationDefinition> = listOf(
        IntegrationDefinition("gemini", "Google Gemini", "AI", IntegrationDefinition.Status.READY, "Chat and planning provider.", settingsRoute = true),
        IntegrationDefinition("elevenlabs", "ElevenLabs", "Voice", IntegrationDefinition.Status.READY, "Natural voice output provider.", settingsRoute = true),
        IntegrationDefinition("supabase", "Supabase Cloud", "Cloud", IntegrationDefinition.Status.READY, "Optional account for synced history, memory, projects, and tasks.", settingsRoute = true),
        IntegrationDefinition("home_assistant", "Home Assistant", "Smart Home", IntegrationDefinition.Status.READY, "Authorized smart-home entity control.", settingsRoute = true),
        IntegrationDefinition("github", "GitHub", "Developer", IntegrationDefinition.Status.SETUP, "Repository access for authorized coding and website projects."),
        IntegrationDefinition("vercel", "Vercel", "Hosting", IntegrationDefinition.Status.SETUP, "Deployment target for supported web projects."),
        IntegrationDefinition("render", "Render", "Cloud", IntegrationDefinition.Status.SETUP, "Cloud service deployment and worker hosting."),
        IntegrationDefinition("cloudflare", "Cloudflare", "Cloud", IntegrationDefinition.Status.SETUP, "DNS, hosting, storage, and edge services."),
        IntegrationDefinition("youtube", "YouTube", "Social", IntegrationDefinition.Status.PLANNED, "Search is supported; account publishing needs an official OAuth adapter."),
        IntegrationDefinition("meta", "Facebook / Instagram", "Social", IntegrationDefinition.Status.PLANNED, "Requires official Meta app review and OAuth permissions."),
        IntegrationDefinition("shopify", "Shopify", "E-commerce", IntegrationDefinition.Status.PLANNED, "Store operations require an approved Shopify app."),
        IntegrationDefinition("woocommerce", "WooCommerce", "E-commerce", IntegrationDefinition.Status.PLANNED, "Store operations require a site URL and scoped REST keys."),
        IntegrationDefinition("whatsapp_business", "WhatsApp Business", "Messaging", IntegrationDefinition.Status.PLANNED, "Only official Business API flows are supported."),
        IntegrationDefinition("bkash", "bKash Merchant", "Payments", IntegrationDefinition.Status.PLANNED, "Requires legitimate merchant credentials and user approval."),
        IntegrationDefinition("nagad", "Nagad Merchant", "Payments", IntegrationDefinition.Status.PLANNED, "Requires legitimate merchant credentials and user approval."),
        IntegrationDefinition("s3", "S3-compatible Storage", "Storage", IntegrationDefinition.Status.PLANNED, "For backups and generated files after an adapter is enabled.")
    )
}
