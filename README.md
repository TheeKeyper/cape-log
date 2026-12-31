# Cape Log

A collection-log-style checklist of everything worn in the cape slot in Old School RuneScape: capes, cloaks, quivers, backpacks and more. Every cape starts out red. When you get one, it turns green with the date you got it.

## What it does

* Lists 251 capes in groups like Skill capes, Max capes, Combat, Raids and Team capes, with what you need to get each one.
* Pops up a banner, like the collection log, and plays a sound the first time you get a cape.
* Has a **Bonus** group for event capes and capes you can't get anymore. They don't count toward your total.
* Keeps a separate log for each of your OSRS accounts.

## What counts

* A cape is logged when it comes into your inventory. You don't have to wear it, but you do need the cape itself: a 99 without the skill cape doesn't count.
* Every cape is red when you first install the plugin, even ones you are wearing or have in your bank. They turn green the next time they come into your inventory, or when you use **Import capes**.
* A cape made from other capes logs those too. A Fire max cape also logs the Max cape and the Fire cape.
* Locked, broken, trimmed and similar versions share one spot with the normal cape.

## Using it

* **Cape Log** (the big button): opens your log in a big window. Use the tabs across the top, the types on the left or the search box to find a cape. **Pictures** switches between pictures from the OSRS Wiki and the game's own. A cape you don't have yet has a grayed out picture.
* **Import capes:** fills in capes you already have, from what you carry and wear, your bank and the game's collection log. Open your bank first, and open the collection log and click its Search button. Imported capes say "Already owned" instead of a date.
* **Right-click a cape:** mark it as done or not done, change its date, open its wiki page, edit it or remove it from your list.
* **More...:** add a cape, look for new capes (Refresh list), save or load a backup, or report a problem.

## Network use

The plugin only connects to the OSRS Wiki (oldschool.runescape.wiki), to get cape pictures. Each picture is downloaded once, the first time that cape is shown in the big window, and saved on your computer. The wiki's server can see your IP address, but no account, character or game data is sent. Set **Pictures** to **Game** and nothing is downloaded.

## Your data

Each account's log is stored in RuneLite's per-account settings. A few seconds after a change, a safety copy is saved in the plugin's own data folder inside your RuneLite folder. If your settings are ever lost, damaged or older than that copy, the log is restored from it.
