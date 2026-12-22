# EssentialsJ

A paper plugin providing essential commands and features in one plugin.
Unlike other plugins like EssentialsX that have tens of separate modules
EssentialsJ makes it simple by including many essential features in one plugin
no pre-config hould be required
## Compatibility

- Intended server range: Minecraft 1.17 through 1.21.11.
- Compiled against Paper API 1.17.1.
- Compiled for Java 16 bytecode. Minecraft 1.17 servers need Java 16; newer
  Minecraft servers require their own newer Java runtime (Java 21 for 1.20.5+).
- Holograms use invisible, persistent armour stands rather than TextDisplay
  entities, which are not available before Minecraft 1.19.4.

Compile with Maven:

    mvn clean package

Output: `target/EssentialsJ-1.0.0.jar`

Main class: `me.jjonlinux.essentialsj.EssentialsJ`


# Commands:
### tpa

description: Request to teleport to another player.
   
usage: /tpa <player>  
<br>
<br>
### tpaccept

description: Accept a teleport request.

usage: /tpaccept
<br>
<br>
### tpdeny

description: Deny a teleport request.

usage: /tpdeny
<br>
<br>
### spawn

description: Teleport to world spawn.

usage: /spawn
<br>
<br>
### sethome 

description: Set a named home.

usage: /sethome `<name>`
<br>
<br>
### home

description: Teleport to a named home.

usage: /home `<name>`
<br>
<br>
### delhome

description: Delete one of your named homes.

usage: /delhome `<name>`

### reload-config

description: Reload EssentialsJ configuration.

usage: /reload-config

permission: essentialsj.reload
<br>
<br>
### bed

description: Teleport to your last bed spawn.

usage: /bed
<br>
<br>
### hologram

description: Create a text hologram.

usage: /hologram `<x>` `<y>` `<z>` `<line1>`, `<line2>`, ...
<br>
<br>
### delhologram

description: Delete an EssentialsJ hologram at the given coordinates.

usage: /delhologram `<x>` `<y>` `<z>`
<br>
<br>
### setautolog

description: Add an automatic chat log entry.

usage: /setautolog `<message>` `<trigger>`

permission: essentialsj.setautolog
<br>
<br>
### delautolog

description: Delete a matching automatic log entry.

usage: /delautolog `<message>` `<trigger>`

permission: essentialsj.setautolog
<br>
<br>
### afk

description: Toggle AFK mode.

usage: /afk

<br>
<br>
<br>

# NOTE: 

<br>
- delautolog doesn't seem to work despite trying to fix it multiple times, I'll have to return to it another day
