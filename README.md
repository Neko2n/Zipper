## Zipper - Resource & Data Manager for Modpacks

Utility for integrating resource & data packs into modpacks, both from local files and from the web.

![The resource packs screen before & after setting up Zipper](https://cdn.modrinth.com/data/zOHaPUlx/images/4d7dd8159b55a023ec300aee0e924df0496a2f25.png)

### Pack Integration

Zipper allows you to more closely integrate resource & data packs into your modpacks.

Add packs in the configuration GUI, where you can decide how packs load and in what order.

### Modpack Resources

Zipper creates a "modpack" folder in your resourcepacks and datapacks folders. Any assets placed in these folders will override any other assets bundled with your modpack.

The modpack resources are displayed in selection screens as a pack named "Modpack Resources", or "Game Resources" if <code>condenseGameResources</code> is enabled (see below).

All text and textures can be modified through resource packs, so you can change how this pack looks however you'd like.

### Configurable UX

Zipper provides the following settings for configuring the user experience of your modpack:
- <code>condenseGameResources</code> - Hides the "vanilla" and "mod resources" packs from the pack lists, condensing them into the Modpack Resources pack. The Modpack Resources pack is re-named to Game Resources when this feature is enabled.
- <code>customClientResourcesEnabled</code> - When disabled, players can't load their own resource packs. Great for modpacks which need strict control over the user experience. You can still ship optional packs for users to enable/disable.
- <code>customServerDataEnabled</code> - When disabled, players can't load their own data packs. Also great for modpacks which need strict control over the user experience. You can still ship optional packs for users to enable/disable.
- <code>disableCompatibilityWarnings</code> - Toggles the red highlight over resource & data packs provided by Zipper that are marked as incompatible with the running Minecraft version.
As well as numerous other settings for tuning the visibility of Zipper for your players, such as production mode which hides the config screen button.

### Pack "Modes"

There are four pack modes:
- INTEGRATED - Loads as part of your modpack resources, and cannot be changed by players.
- OPTIONAL_ENABLED - The pack is **on** by default, but players can disable it.
- OPTIONAL_DISABLED - The pack is **off** by default, but players can enable it.
- DISABLED - The pack is forcibly disabled and hidden.

Packs in **INTEGRATED** mode are listed in the credits of the modpack resources pack instead. Unless they were built-in packs, which don't need crediting.

All built-in packs added to the game by vanilla, mods, or other sources are automatically assigned modes. You can change these modes to alter how built-in packs are loaded into the game. No more hundreds of random built-in packs clogging up the selection screens!

### Download Packs From the Web

Zipper allows you to configure your modpack to download resource & data packs from the internet, should they not already exist on the user's machine.

This is done through "project slugs", found in the URL for the pack on corresponding distribution websites (currently only supports Modrinth and CurseForge)

This requires an internet connection and permission to download files from the web. You should probably avoid using this feature unless necessary.

=================================================

### AI Disclosure

**No AI was used in the direct creation of any code, text, or other assets in this project.**

I **do** use AI as a search engine / a general "how do I do this?" tool. It's a great replacement for stack overflow.
