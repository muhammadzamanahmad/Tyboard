package com.tynote.tyboard.ime

import android.graphics.Paint

data class Emoji(val char: String, val keywords: String)

data class EmojiCategory(val id: String, val icon: String, val name: String, val emojis: List<Emoji>)

/** Skin-tone (Fitzpatrick) variations: applied to emoji whose base character supports them on this device. */
object EmojiTone {
    private val modifiers = intArrayOf(0, 0x1F3FB, 0x1F3FC, 0x1F3FD, 0x1F3FE, 0x1F3FF)
    private val paint = Paint()
    private val cache = HashMap<String, String?>()

    /** Returns the tone-adjusted emoji, or the emoji unchanged when [tone] is 0 or it has no variants. */
    fun apply(e: String, tone: Int): String {
        if (tone <= 0 || tone >= modifiers.size || e.isEmpty()) return e
        val key = e + "#" + tone
        if (cache.containsKey(key)) return cache[key] ?: e
        val first = e.codePointAt(0)
        var rest = e.substring(Character.charCount(first))
        if (rest.startsWith("\uFE0F")) rest = rest.substring(1)
        val candidate = StringBuilder().appendCodePoint(first).appendCodePoint(modifiers[tone]).append(rest).toString()
        val ok = first >= 0x261D && runCatching { paint.hasGlyph(candidate) }.getOrDefault(false)
        cache[key] = if (ok) candidate else null
        return if (ok) candidate else e
    }

    fun supports(e: String): Boolean = apply(e, 1) != e

    /** Removes any skin-tone modifier so tones can be re-applied. */
    fun base(e: String): String {
        if (e.codePoints().noneMatch { it in 0x1F3FB..0x1F3FF }) return e
        val sb = StringBuilder()
        e.codePoints().filter { it !in 0x1F3FB..0x1F3FF }.forEach { sb.appendCodePoint(it) }
        return sb.toString()
    }
}

object EmojiData {

    private const val SMILEYS = """
😀 grinning smile happy
😃 smiley happy joy
😄 smile happy laugh
😁 grin beaming teeth
😆 laughing satisfied haha
😅 sweat smile nervous
🤣 rofl rolling laughing lol
😂 joy tears laugh lol
🙂 slight smile
🙃 upside down silly
😉 wink
😊 blush smile happy
😇 angel innocent halo
🥰 love hearts smiling adore
😍 heart eyes love
🤩 star struck wow
😘 kiss blowing love
😗 kissing
😚 kissing closed eyes
😋 yum delicious tasty
😛 tongue
😜 wink tongue crazy
🤪 zany crazy goofy
😝 squinting tongue
🤑 money mouth rich
🤗 hug hugging
🤭 giggle oops hand over mouth
🤫 shush quiet secret
🤔 thinking hmm
🤐 zipper mouth secret
🤨 raised eyebrow skeptical
😐 neutral
😑 expressionless
😶 no mouth silent
😏 smirk
😒 unamused
🙄 eye roll
😬 grimace awkward
😮‍💨 exhale sigh relief
🤥 lying pinocchio
😌 relieved calm
😔 pensive sad
😪 sleepy
🤤 drooling
😴 sleeping zzz tired
😷 mask sick
🤒 thermometer sick fever
🤕 bandage hurt injured
🤢 nauseated sick
🤮 vomit sick
🤧 sneeze cold
🥵 hot overheated
🥶 cold freezing
🥴 woozy dizzy drunk
😵 dizzy knocked out
🤯 mind blown exploding head
🤠 cowboy
🥳 party celebrate birthday
😎 cool sunglasses
🤓 nerd glasses geek
🧐 monocle curious
😕 confused
😟 worried
🙁 frown sad
☹️ frowning sad
😮 open mouth surprised
😯 hushed
😲 astonished shocked
😳 flushed embarrassed
🥺 pleading puppy eyes
😦 frowning open mouth
😧 anguished
😨 fearful scared
😰 anxious sweat
😥 sad relieved
😢 cry tear sad
😭 sobbing loud cry
😱 scream fear shocked
😖 confounded
😣 persevering
😞 disappointed sad
😓 downcast sweat
😩 weary tired
😫 tired exhausted
🥱 yawn bored
😤 triumph huff angry
😡 pouting angry rage
😠 angry mad
🤬 cursing swearing angry
😈 devil smiling imp
👿 angry devil
💀 skull dead
💩 poop
🤡 clown
👻 ghost
👽 alien
🤖 robot
😺 cat smile
😸 cat grin
😹 cat joy
😻 cat heart eyes
🙈 see no evil monkey
🙉 hear no evil monkey
🙊 speak no evil monkey
"""

    private const val PEOPLE = """
👋 wave hello bye hand
🤚 raised back hand
✋ raised hand stop high five
🖖 vulcan spock
👌 ok perfect hand
🤌 pinched fingers italian
✌️ victory peace
🤞 crossed fingers luck
🤟 love you gesture
🤘 rock horns metal
🤙 call me shaka
👈 point left
👉 point right
👆 point up
👇 point down
☝️ index up
👍 thumbs up like yes good
👎 thumbs down dislike no
✊ fist raised
👊 punch fist bump
🤛 left fist
🤜 right fist
👏 clap applause
🙌 raising hands celebrate hooray
👐 open hands
🤲 palms up
🤝 handshake deal
🙏 pray thanks please folded hands
✍️ writing hand
💪 muscle strong flex
🦾 mechanical arm
🧠 brain smart
👀 eyes look
👁️ eye
👅 tongue
👄 mouth lips
👶 baby
🧒 child
👦 boy
👧 girl
🧑 person adult
👨 man
👩 woman
🧓 older person
👴 old man grandfather
👵 old woman grandmother
👮 police officer
👷 construction worker
🧑‍⚕️ health worker doctor nurse
🧑‍🎓 student graduate
🧑‍🏫 teacher
🧑‍💻 technologist developer coder
🧑‍🍳 cook chef
🧑‍🚀 astronaut
🦸 superhero
🧙 mage wizard
🧚 fairy
🧛 vampire
🧜 merperson
🧞 genie
🧟 zombie
💃 dancer dance
🕺 man dancing
🚶 walking
🏃 running run
🧘 yoga meditation lotus
💑 couple heart
👪 family
"""

    private const val ANIMALS = """
🐶 dog puppy
🐱 cat kitten
🐭 mouse
🐹 hamster
🐰 rabbit bunny
🦊 fox
🐻 bear
🐼 panda
🐨 koala
🐯 tiger
🦁 lion
🐮 cow
🐷 pig
🐸 frog
🐵 monkey
🐔 chicken
🐧 penguin
🐦 bird
🐤 baby chick
🦆 duck
🦅 eagle
🦉 owl
🦇 bat
🐺 wolf
🐗 boar
🐴 horse
🦄 unicorn
🐝 bee
🐛 bug caterpillar
🦋 butterfly
🐌 snail
🐞 ladybug
🐜 ant
🕷️ spider
🦂 scorpion
🐢 turtle
🐍 snake
🦎 lizard
🐙 octopus
🦑 squid
🦀 crab
🐠 tropical fish
🐟 fish
🐬 dolphin
🐳 whale
🦈 shark
🐊 crocodile
🐘 elephant
🦒 giraffe
🦓 zebra
🐪 camel
🐑 sheep
🐐 goat
🌵 cactus
🎄 christmas tree
🌲 evergreen tree
🌳 tree
🌴 palm tree
🌱 seedling plant
🌿 herb leaf
🍀 clover luck
🍁 maple leaf autumn
🍂 fallen leaf
🌷 tulip flower
🌹 rose flower love
🌻 sunflower
🌼 blossom flower
💐 bouquet flowers
🍄 mushroom
"""

    private const val FOOD = """
🍏 green apple
🍎 apple red
🍐 pear
🍊 orange tangerine
🍋 lemon
🍌 banana
🍉 watermelon
🍇 grapes
🍓 strawberry
🫐 blueberries
🍒 cherries
🍑 peach
🥭 mango
🍍 pineapple
🥥 coconut
🥝 kiwi
🍅 tomato
🥑 avocado
🍆 eggplant
🥔 potato
🥕 carrot
🌽 corn
🌶️ hot pepper chili spicy
🥒 cucumber
🥦 broccoli
🧄 garlic
🧅 onion
🍞 bread
🥐 croissant
🥖 baguette
🧀 cheese
🥚 egg
🍳 cooking fried egg
🥞 pancakes
🥓 bacon
🥩 steak meat
🍗 chicken leg poultry
🍖 meat bone
🌭 hot dog
🍔 hamburger burger
🍟 fries
🍕 pizza
🥪 sandwich
🌮 taco
🌯 burrito
🥗 salad
🍝 spaghetti pasta
🍜 ramen noodles
🍲 stew pot
🍛 curry rice
🍣 sushi
🍤 shrimp fried
🍙 rice ball
🍚 rice
🍦 ice cream soft serve
🍩 doughnut donut
🍪 cookie
🎂 birthday cake
🍰 cake shortcake
🧁 cupcake
🍫 chocolate
🍬 candy
🍭 lollipop
🍯 honey
🥛 milk glass
☕ coffee hot beverage
🍵 tea matcha
🧃 juice box
🥤 cup straw soda
🍺 beer
🍷 wine
🥂 cheers clinking glasses
🍸 cocktail martini
🍹 tropical drink
🥄 spoon
🍴 fork knife
"""

    private const val ACTIVITIES = """
⚽ soccer football
🏀 basketball
🏈 american football
⚾ baseball
🎾 tennis
🏐 volleyball
🏉 rugby
🎱 pool billiards
🏓 ping pong
🏸 badminton
🥊 boxing glove
🥋 martial arts
⛳ golf
🏹 archery
🎣 fishing
🎽 running shirt
🛹 skateboard
🏂 snowboard
🏄 surfing
🚴 biking cycling
🏆 trophy winner
🥇 gold medal first
🥈 silver medal second
🥉 bronze medal third
🏅 sports medal
🎖️ military medal
🎫 ticket
🎪 circus tent
🎭 theater masks drama
🎨 art palette painting
🎬 clapper movie film
🎤 microphone karaoke sing
🎧 headphones music
🎼 music score
🎹 piano keyboard
🥁 drum
🎷 saxophone
🎺 trumpet
🎸 guitar
🎻 violin
🎲 dice game
♟️ chess
🎯 dart bullseye target
🎳 bowling
🎮 video game controller
🧩 puzzle
🎉 party popper celebrate tada
🎊 confetti ball
🎈 balloon
🎁 gift present
🎀 ribbon
"""

    private const val TRAVEL = """
🚗 car automobile
🚕 taxi
🚌 bus
🚎 trolleybus
🏎️ race car
🚓 police car
🚑 ambulance
🚒 fire engine
🚚 truck delivery
🚜 tractor
🏍️ motorcycle
🚲 bicycle bike
🛴 kick scooter
🚂 locomotive train
🚆 train
🚇 metro subway
✈️ airplane flight plane
🛫 takeoff departure
🛬 landing arrival
🚀 rocket launch
🛸 flying saucer ufo
🚁 helicopter
⛵ sailboat
🚢 ship
⚓ anchor
🚧 construction
⛽ fuel pump gas
🚦 traffic light
🗺️ world map
🗽 statue of liberty
🗼 tokyo tower
🏰 castle
🏯 japanese castle
🎡 ferris wheel
⛰️ mountain
🏔️ snow mountain
🌋 volcano
🏕️ camping
🏖️ beach umbrella
🏝️ desert island
🏠 house home
🏡 house garden
🏢 office building
🏥 hospital
🏦 bank
🏨 hotel
🏫 school
⛪ church
🕌 mosque
🕍 synagogue
⛲ fountain
🌅 sunrise
🌄 sunrise mountains
🌆 cityscape dusk
🌉 bridge night
☀️ sun sunny
🌙 crescent moon night
⭐ star
🌟 glowing star
✨ sparkles
⚡ lightning bolt zap
🔥 fire hot lit
🌈 rainbow
☁️ cloud
🌧️ rain cloud
⛈️ thunderstorm
❄️ snowflake snow
☃️ snowman
🌊 wave ocean water
💧 droplet water
"""

    private const val OBJECTS = """
⌚ watch
📱 phone mobile smartphone
💻 laptop computer
🖥️ desktop computer
⌨️ keyboard
🖱️ computer mouse
💾 floppy disk save
💿 cd disc
📷 camera
📹 video camera
🎥 movie camera
📺 television tv
📻 radio
⏰ alarm clock
⏳ hourglass
🔋 battery
🔌 electric plug
💡 light bulb idea
🔦 flashlight
🕯️ candle
💰 money bag
💵 dollar cash banknote
💳 credit card
💎 gem diamond
🔧 wrench tool
🔨 hammer
🛠️ tools
⚙️ gear settings
🔩 nut bolt
🔗 link chain
🧲 magnet
💣 bomb
🔪 knife
🛡️ shield
🔮 crystal ball
💊 pill medicine
💉 syringe vaccine
🌡️ thermometer
🧹 broom
🧺 basket laundry
🧻 toilet paper
🚪 door
🛏️ bed
🛋️ couch sofa
🚽 toilet
🚿 shower
🛁 bathtub
🔑 key
🗝️ old key
✉️ envelope mail email
📧 e-mail
📦 package box parcel
📝 memo note write
📁 file folder
📅 calendar date
📌 pushpin pin
📎 paperclip
✂️ scissors
📏 ruler
🔒 lock locked secure
🔓 unlocked
🔍 magnifying glass search
🔔 bell notification
📣 megaphone
📢 loudspeaker
📚 books
📖 open book read
🎓 graduation cap
💼 briefcase work
👓 glasses
🕶️ sunglasses
👔 necktie
👕 t-shirt
👖 jeans
👗 dress
👟 sneaker shoe
👑 crown king queen
💍 ring
👜 handbag
🎒 backpack
"""

    private const val SYMBOLS = """
❤️ red heart love
🧡 orange heart
💛 yellow heart
💚 green heart
💙 blue heart
💜 purple heart
🖤 black heart
🤍 white heart
🤎 brown heart
💔 broken heart
❣️ heart exclamation
💕 two hearts
💞 revolving hearts
💓 beating heart
💗 growing heart
💖 sparkling heart
💘 heart arrow cupid
💝 heart ribbon
💯 hundred perfect score
💢 anger symbol
💥 collision boom
💫 dizzy star
💦 sweat droplets
💨 dash wind
💬 speech balloon chat
💭 thought balloon
💤 zzz sleep
✅ check mark done
☑️ ballot check
✔️ check
❌ cross mark no wrong
❎ cross mark button
➕ plus add
➖ minus
✖️ multiply
➗ divide
❓ question mark
❔ white question
❗ exclamation red
❕ white exclamation
‼️ double exclamation
⁉️ exclamation question
⚠️ warning caution
🚫 prohibited no
⛔ no entry
🔞 no under eighteen
♻️ recycle
🔴 red circle
🟠 orange circle
🟡 yellow circle
🟢 green circle
🔵 blue circle
🟣 purple circle
⚫ black circle
⚪ white circle
🔺 red triangle up
🔻 red triangle down
▶️ play
⏸️ pause
⏹️ stop
⏩ fast forward
⏪ rewind
🔀 shuffle
🔁 repeat
➡️ right arrow
⬅️ left arrow
⬆️ up arrow
⬇️ down arrow
↩️ return arrow
🔝 top
🆗 ok button
🆕 new
🆓 free
🆘 sos
ℹ️ information
Ⓜ️ metro m
™️ trademark
©️ copyright
®️ registered
➰ curly loop
〰️ wavy dash
"""

    private const val FLAGS = """
🏁 chequered flag race finish
🚩 triangular flag
🏳️ white flag
🏴 black flag
🏳️‍🌈 rainbow flag pride
🇺🇸 flag united states usa america
🇬🇧 flag united kingdom uk britain
🇨🇦 flag canada
🇦🇺 flag australia
🇮🇳 flag india
🇵🇰 flag pakistan
🇧🇩 flag bangladesh
🇦🇪 flag united arab emirates uae
🇸🇦 flag saudi arabia
🇹🇷 flag turkey
🇪🇬 flag egypt
🇳🇬 flag nigeria
🇿🇦 flag south africa
🇧🇷 flag brazil
🇦🇷 flag argentina
🇲🇽 flag mexico
🇪🇸 flag spain
🇫🇷 flag france
🇩🇪 flag germany
🇮🇹 flag italy
🇵🇹 flag portugal
🇳🇱 flag netherlands
🇸🇪 flag sweden
🇷🇺 flag russia
🇺🇦 flag ukraine
🇨🇳 flag china
🇯🇵 flag japan
🇰🇷 flag south korea
🇮🇩 flag indonesia
🇲🇾 flag malaysia
🇵🇭 flag philippines
🇹🇭 flag thailand
🇻🇳 flag vietnam
"""

    private fun parse(raw: String): List<Emoji> = raw.lines().mapNotNull { line ->
        val l = line.trim()
        if (l.isEmpty()) return@mapNotNull null
        val i = l.indexOf(' ')
        if (i < 0) Emoji(l, "") else Emoji(l.substring(0, i), l.substring(i + 1))
    }

    private val rawCategories = listOf(
        Triple("smileys", "😀", "Smileys") to SMILEYS,
        Triple("people", "👋", "People") to PEOPLE,
        Triple("animals", "🐶", "Animals & nature") to ANIMALS,
        Triple("food", "🍔", "Food & drink") to FOOD,
        Triple("activities", "⚽", "Activities") to ACTIVITIES,
        Triple("travel", "🚗", "Travel & weather") to TRAVEL,
        Triple("objects", "💡", "Objects") to OBJECTS,
        Triple("symbols", "❤️", "Symbols") to SYMBOLS,
        Triple("flags", "🏁", "Flags") to FLAGS
    )

    /** Categories filtered to the emoji this device can actually draw. */
    fun categories(): List<EmojiCategory> {
        val paint = Paint()
        return rawCategories.map { (meta, raw) ->
            val list = parse(raw).filter { runCatching { paint.hasGlyph(it.char) }.getOrDefault(true) }
            EmojiCategory(meta.first, meta.second, meta.third, list)
        }.filter { it.emojis.isNotEmpty() }
    }

    fun search(all: List<EmojiCategory>, query: String, limit: Int = 40): List<Emoji> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val parts = q.split(" ").filter { it.isNotEmpty() }
        val out = ArrayList<Emoji>()
        for (c in all) for (e in c.emojis) {
            val words = e.keywords.lowercase().split(" ")
            val hit = parts.all { p -> words.any { it.startsWith(p) } }
            if (hit) out.add(e)
        }
        // best matches first: those whose first keyword starts with the query
        out.sortBy { if (it.keywords.lowercase().startsWith(parts[0])) 0 else 1 }
        return out.take(limit)
    }
}
