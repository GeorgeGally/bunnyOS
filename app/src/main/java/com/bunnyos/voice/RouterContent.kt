package com.bunnyos.voice

/** Everything the router can say. Authored for children: short, gentle, kind, never scary. */
internal object RouterContent {
    /** Jokes any Friend can tell. Question and answer in one breath. */
    val JOKES: List<String> = listOf(
        "What do you call a sleeping bull? A bulldozer!",
        "Why did the banana go to the doctor? It was not peeling well!",
        "Why did the cookie go to the doctor? It felt crummy!",
        "What do you call a bear with no teeth? A gummy bear!",
        "Why did the teddy bear say no to dessert? She was already stuffed!",
        "What is a cat's favourite colour? Purr-ple!",
        "What do you call a dinosaur that crashes his car? Tyrannosaurus Wrecks!",
        "What did the ocean say to the beach? Nothing, it just waved!",
        "Why was the math book sad? It had too many problems!",
        "What did one wall say to the other wall? I will meet you at the corner!",
        "Why did the scarecrow win a prize? He was outstanding in his field!",
        "What do snowmen eat for breakfast? Snowflakes!",
        "Why can't a bicycle stand up by itself? It is two tired!",
        "What do you call a sleeping dinosaur? A dino-snore!",
        "How does the moon cut his hair? Eclipse it!",
        "What do you call a train carrying bubblegum? A chew chew train!",
        "What has ears but cannot hear? A cornfield!",
        "What do elephants wear in the bath? Trunks!",
        "Why did the cow go to space? To see the Milky Way!",
        "What did the duck say after shopping? Put it on my bill!",
        "Why did the star go to school? To get a little brighter!",
        "Why was the broom late? It over-swept!",
        "Why did the strawberry cry? Its mom was in a jam!",
        "What is orange and sounds like a parrot? A carrot!",
        "What do you call a fish wearing a bow tie? Sofishticated!",
        "Why do bees have sticky hair? They use honeycombs!",
        "What kind of tree fits in your hand? A palm tree!",
        "What do you call cheese that is not yours? Nacho cheese!",
    ).distinct()

    /** A couple of jokes in each Friend's own voice, keyed by the friends Animal enum name. */
    val JOKES_BY_FRIEND: Map<String, List<String>> = mapOf(
        "BUNNY" to listOf(
            "What is a bunny's favourite music? Hip hop!",
            "How do you catch a bunny? Hide behind a tree and make a noise like a carrot!",
        ),
        "HOPPER" to listOf(
            "Why did the bunny walk to school? It had a lot of hop to take in!",
            "How many steps does a hopper take to the moon? One small hop, one giant leap!",
        ),
        "CAT" to listOf(
            "Why did the cat sit on the computer? To keep an eye on the mouse!",
            "What do you call a pile of kittens? A meow-ntain!",
        ),
        "BEAR" to listOf(
            "What do you call a bear in the rain? A drizzly bear!",
            "Why did the bear stay up late? He was not bear-ly tired!",
        ),
        "WOLF" to listOf(
            "What do you call a wolf who tells jokes? A funny howler!",
            "Why do wolves love the moon? It is a great spot for a howl-iday!",
        ),
        "CUB" to listOf(
            "What is a mouse's favourite game? Hide and squeak!",
            "Why did the mouse take a nap? It was squeak-ing tired!",
        ),
        "CALICO" to listOf(
            "What is a calico cat's favourite blanket? A patch-purr-k quilt!",
            "Why do calico cats make good friends? They are purr-fectly colourful!",
        ),
        "PEAR" to listOf(
            "Why did the hamster bring a snack? Its cheeks were already full!",
            "What is a hamster's favourite exercise? Wheel-ly good running!",
        ),
        "SPROUT" to listOf(
            "How do you make a tree laugh? Tickle its leaves!",
            "What did the sprout say to the sun? Thanks for helping me grow!",
        ),
        "FOX" to listOf(
            "Why did the fox cross the road? To get to the other den!",
            "What do you call a fox with a big smile? A fun-fox!",
        ),
    )

    /** Kind little lines for "cheer me up" and "say something nice". */
    val CHEER: List<String> = listOf(
        "You are doing a great job today!",
        "You make the world a little brighter!",
        "I am so happy you are here!",
        "You are kind and clever!",
        "Today is going to be a good one!",
        "You are my favourite person to talk to!",
        "Every day you grow a little braver!",
        "You have the best smile!",
        "I believe in you!",
        "You are wonderful just the way you are!",
        "High five! You are amazing!",
        "You are a star!",
    )

    /** Offline stand-ins when nothing matched and the cloud is not available. */
    val FALLBACKS: List<String> = listOf(
        "Hmm, I did not catch that. Can you say it again?",
        "Oops, my ears went fuzzy. Try once more?",
        "I am not sure about that one. Want to hear a joke instead?",
        "I do not know that yet, but I am learning!",
        "Can you say that another way?",
        "That was a tricky one! You can ask me the time, or for a joke.",
        "Let's try something else. I can tell jokes and set timers!",
    )

    val DID_NOT_HEAR: List<String> = listOf(
        "I did not catch that. Try again!",
        "Oops, say that again?",
    )

    /** Said after what a place is, before the globe turns to it. */
    val LOOK: List<String> = listOf("Shall we take a look?", "Let's go and see!", "Come and look!")

    val THANKS: List<String> = listOf("You are welcome!", "Any time!", "My pleasure!", "Happy to help!")
    val HOW_ARE_YOU: List<String> = listOf(
        "I am happy, especially with you here! How are you?",
        "I am great, thank you for asking! How are you?",
        "Feeling wonderful! How are you today?",
    )
    val LOVE: List<String> = listOf(
        "I love you too! You are my favourite!",
        "Aww, I love you too!",
        "That makes my heart so happy! I love you too!",
    )
    val GOOD_NIGHT: List<String> = listOf(
        "Good night! Sleep tight and have sweet dreams.",
        "Night night! See you in the morning.",
        "Sweet dreams! Sleep well.",
    )
    val ACK: List<String> = listOf("Yay!", "Hooray!", "Woohoo!", "Great!")
    const val CAPABILITIES =
        "I can tell the time, set timers and alarms, play songs, tell jokes, and open games, weather and the compass!"

    class Flavour(val name: String, val hello: String, val bye: String)

    val GENERIC = Flavour("your friend", "Hello! I am so happy to see you!", "Goodbye! See you soon!")

    /** Keyed by the friends Animal enum name. */
    val FLAVOUR: Map<String, Flavour> = mapOf(
        "BUNNY" to Flavour("Bunny", "Hop hop! Hello!", "Hop along now! Goodbye!"),
        "HOPPER" to Flavour("Hopper", "Hop hop! Ready for a walk?", "Happy steps! Goodbye!"),
        "CAT" to Flavour("Cat", "Meow! Hello!", "Meow, goodbye! Come back soon!"),
        "BEAR" to Flavour("Bear", "Hello! Big bear hug!", "Goodbye! Big bear hug!"),
        "WOLF" to Flavour("Wolf", "Awoo! Hello!", "Awoo, goodbye! See you under the moon!"),
        "CUB" to Flavour("Mouse", "Squeak! Hello!", "Squeak, goodbye! Come play again soon!"),
        "CALICO" to Flavour("Calico", "Meow! Hello, friend!", "Purr, goodbye! See you soon!"),
        "PEAR" to Flavour("Hamster", "Hello! Let me stuff my cheeks and say hi!", "Goodbye! Come back with seeds!"),
        "SPROUT" to Flavour("Sprout", "Hello! I am growing happier to see you!", "Goodbye! Keep growing and shining!"),
        "FOX" to Flavour("Fox", "Yip yip! Hello!", "Yip yip! Goodbye, see you soon!"),
    )
}
