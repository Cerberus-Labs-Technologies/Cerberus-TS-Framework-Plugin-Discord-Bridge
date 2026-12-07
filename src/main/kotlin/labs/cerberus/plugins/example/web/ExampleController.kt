package labs.cerberus.plugins.example.web

import labs.cerberus.plugins.example.ExamplePlugin
import labs.cerberus.ts.rest.RequestMapping
import labs.cerberus.ts.rest.RequestMethod
import labs.cerberus.ts.rest.RestController

@RestController("/status")
class ExampleController(private val plugin: ExamplePlugin) {
    // Automatically mounted under /api/plugins/<plugin-id>/status, with bearer auth.
    @RequestMapping(RequestMethod.GET, "")
    fun status() = mapOf(
        "name" to plugin.name,
        "version" to plugin.description.version,
        "enabled" to plugin.isEnabled,
        "greeting" to plugin.config.getString("greeting", "Hallo {name}!")
    )
}
