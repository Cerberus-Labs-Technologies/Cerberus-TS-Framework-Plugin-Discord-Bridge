package labs.cerberus.plugins.example.command

import labs.cerberus.ts.command.Command
import labs.cerberus.ts.command.CommandExecutor
import labs.cerberus.ts.command.CommandSender

class GreetingCommand(private val greeting: () -> String) : CommandExecutor {
    override fun onCommand(sender: CommandSender, command: Command, label: String, args: Array<String>): Boolean {
        // Returning false displays the usage declared in plugin.yml, including aliases.
        if (args.size > 1) return false
        val name = args.firstOrNull() ?: sender.name
        sender.sendMessage(greeting().replace("{name}", name))
        return true
    }
}
