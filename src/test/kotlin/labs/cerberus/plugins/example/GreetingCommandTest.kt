package labs.cerberus.plugins.example

import labs.cerberus.plugins.example.command.GreetingCommand
import labs.cerberus.ts.command.Command
import labs.cerberus.ts.command.CommandSender
import kotlin.test.*

class GreetingCommandTest {
    private class Sender(override val name: String = "Änne | Test") : CommandSender {
        val messages = mutableListOf<String>()
        override fun sendMessage(message: String) { messages += message }
        override fun hasPermission(permission: String) = false
    }
    private val command = Command("example", "", "<command> [Name]", listOf("ex"), null)

    @Test fun `no argument greets the actual sender including special characters`() {
        val sender = Sender()
        assertTrue(GreetingCommand { "Hallo {name}!" }.onCommand(sender, command, "example", emptyArray()))
        assertEquals(listOf("Hallo Änne | Test!"), sender.messages)
    }
    @Test fun `quoted name is accepted as one argument also through an alias`() {
        val sender = Sender()
        assertTrue(GreetingCommand { "Hi {name}." }.onCommand(sender, command, "ex", arrayOf("Kotlin Welt")))
        assertEquals(listOf("Hi Kotlin Welt."), sender.messages)
    }
    @Test fun `extra arguments delegate usage to framework without sending a greeting`() {
        val sender = Sender()
        assertFalse(GreetingCommand { "Hallo {name}!" }.onCommand(sender, command, "example", arrayOf("too", "many")))
        assertTrue(sender.messages.isEmpty())
    }
    @Test fun `configuration is read per invocation so reloads take effect`() {
        var text = "Hallo {name}!"
        val executor = GreetingCommand { text }; val sender = Sender("Cerberus")
        executor.onCommand(sender, command, "example", emptyArray())
        text = "Willkommen {name}."
        executor.onCommand(sender, command, "example", emptyArray())
        assertEquals(listOf("Hallo Cerberus!", "Willkommen Cerberus."), sender.messages)
    }
}
