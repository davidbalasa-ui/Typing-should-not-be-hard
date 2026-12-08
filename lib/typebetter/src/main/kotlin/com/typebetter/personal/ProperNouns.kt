package com.typebetter.personal

/**
 * English words that are written with a capital wherever they stand: days, months, holidays, common first
 * names, countries, nationalities and languages, continents, big cities and US states (audit A1-03).
 *
 * The bundled English dictionary (`en.json`) stores every word in lower case, so "monday", "london" and
 * "david" were never capitalised. This list is what says they should be. The keyboard asks it at Space
 * and for a glided word, in English only, the way it asks about the lone pronoun `i`.
 *
 * Two lists:
 * - [ENTRIES]: capitalised on their own ([capitalised]), also with a possessive `'s` (`david's` → David's).
 * - [NAME_ONLY]: names too, but never capitalised on their own, because the lower-case spelling is often meant
 *   as something else: an ordinary word (`china`, `mike`, `tom`, `harry`, `john`, `danish`), or a slip of one key
 *   away from a very common word (`amy`/any, `luke`/like, `tim`/time, `sam`/same, `kate`/late, `owen`/own,
 *   `paris`/pairs, `finnish`/finish, `hungary`/hungry), or a run of words typed without the space (`iran`,
 *   `usa`, `justin`), or the second half of a two-word place whose first half stays lower case (`vegas`,
 *   `diego`). They still count as names where the user's own word list asks ([isName]): a "Tim" the user
 *   added is put right on Space ([TypingRules]), because that is the user's say, not this list's.
 *
 * **What is left out on purpose.** A word is here only when its lower-case spelling is not an everyday
 * English word of its own. So `may`, `march`, `will`, `mark`, `bill`, `rose`, `grace`, `turkey`, `polish`,
 * `nice`, `reading`, `jack`, `frank`, `summer`, `amber` and many more are not, and neither is anything
 * written in lower case in ordinary use (`cologne`, `manila`, `champagne`, `graham`, `roger`). When in
 * doubt a word stays out of [ENTRIES]: a wrong capital is worse than a missing one, because the user has to
 * notice it and take it back. Spellings with inner capitals (`iPhone`) and brand names are not here either,
 * and nor are a few that a slip of one key makes out of a much commoner word (`mali` for mail, `oman` for woman).
 *
 * Plain data and one lookup, built on first use (a few hundred short strings): nothing on the typing path
 * beyond a hash lookup.
 */
object ProperNouns {
    /**
     * The capitalised form of [word], or null: only for a word typed entirely in lower case that is on [ENTRIES],
     * alone or with a possessive `'s` (either apostrophe). Never for a [NAME_ONLY] word.
     */
    fun capitalised(word: String): String? {
        byKey[word]?.let { spelled -> return spelled.takeIf { it != word } }
        for (ending in POSSESSIVE_ENDINGS) {
            if (word.length > ending.length && word.endsWith(ending)) {
                val stem = word.substring(0, word.length - ending.length)
                val spelled = byKey[stem] ?: return null
                return if (spelled == stem) null else spelled + ending
            }
        }
        return null
    }

    /** True when [key] (lower case) is a name or place on either list, whether or not it is capitalised on its own. */
    fun isName(key: String): Boolean = key in byKey || key in nameOnlyKeys

    /** Every entry capitalised on its own, in its written form. For tests and for the list's own checks. */
    val all: List<String> by lazy { ENTRIES.split(WHITESPACE).filter { it.isNotEmpty() } }

    /** Every name that is recognised but never capitalised on its own ([NAME_ONLY]), in its written form. */
    val nameOnly: List<String> by lazy { NAME_ONLY.split(WHITESPACE).filter { it.isNotEmpty() } }

    private val byKey: Map<String, String> by lazy { all.associateBy { it.lowercase(java.util.Locale.ROOT) } }

    private val nameOnlyKeys: Set<String> by lazy { nameOnly.mapTo(HashSet()) { it.lowercase(java.util.Locale.ROOT) } }

    private val WHITESPACE = Regex("\\s+")

    private val POSSESSIVE_ENDINGS = listOf("'s", "\u2019s")

    /** See the class comment: names, but the lower-case spelling is too often meant as something else. */
    private const val NAME_ONLY = """
        China Danish Mike Tom Ben Josh Harry Peter Joe John Donna Tony Brad Jake
        Amy Luke Jim Tim Sam Kate Dave Fred Hugh Owen Linda Brian Paris Finnish Hungary
        Iran USA Justin
        Vegas Diego
    """

    private const val ENTRIES = """
        Monday Tuesday Wednesday Thursday Friday Saturday Sunday
        January February April June July August September October November December
        Christmas Easter Halloween Thanksgiving Hanukkah Ramadan Diwali Passover

        Africa Antarctica Asia Australia Europe America Americas Scandinavia Caribbean Mediterranean Atlantic

        Afghanistan Albania Algeria Andorra Angola Argentina Armenia Austria Azerbaijan Bahamas Bahrain
        Bangladesh Barbados Belarus Belgium Belize Bhutan Bolivia Bosnia Botswana Brazil Britain Brunei
        Bulgaria Burundi Cambodia Cameroon Canada Colombia Congo Croatia Cuba Cyprus Czechia Denmark
        Ecuador Egypt England Eritrea Estonia Ethiopia Fiji Finland France Gabon Gambia Georgia Germany
        Ghana Greece Guatemala Guyana Haiti Honduras Iceland India Indonesia Iraq Ireland
        Israel Italy Jamaica Japan Jordan Kazakhstan Kenya Kosovo Kuwait Kyrgyzstan Laos Latvia Lebanon
        Lesotho Liberia Libya Liechtenstein Lithuania Luxembourg Madagascar Malawi Malaysia Maldives
        Malta Mauritania Mauritius Mexico Moldova Monaco Mongolia Montenegro Morocco Mozambique Myanmar
        Namibia Nepal Netherlands Nicaragua Nigeria Norway Pakistan Palestine Paraguay Peru Philippines
        Poland Portugal Qatar Romania Russia Rwanda Samoa Scotland Senegal Serbia Seychelles Singapore
        Slovakia Slovenia Somalia Spain Sudan Suriname Sweden Switzerland Syria Taiwan Tajikistan Tanzania
        Thailand Tunisia Turkmenistan Uganda Ukraine Uruguay Uzbekistan Venezuela Vietnam Wales Yemen
        Zambia Zimbabwe UK

        American British English French German Spanish Italian Portuguese Dutch Swedish Norwegian
        Russian Ukrainian Chinese Japanese Korean Indian Pakistani Arabic Arab Hebrew Greek Turkish
        Irish Scottish Welsh Canadian Australian Mexican Brazilian Argentinian Egyptian Israeli Iranian
        Iraqi Vietnamese Thai Filipino Indonesian Malaysian Nigerian Kenyan African European Asian Hindi
        Urdu Bengali Punjabi Swahili Latin Hungarian Czech Slovak Romanian Bulgarian Serbian Croatian
        Austrian Swiss Belgian Icelandic Cantonese Persian Scandinavian Hispanic Latino Jewish Muslim
        Islam Islamic Hindu Buddhist Buddhism Christianity Judaism Sikh

        London Berlin Madrid Rome Amsterdam Brussels Vienna Prague Budapest Warsaw Lisbon Dublin
        Edinburgh Glasgow Manchester Liverpool Birmingham Leeds Sheffield Bristol Cardiff Belfast Oxford
        Cambridge Brighton Newcastle Nottingham Leicester Southampton Stockholm Oslo Copenhagen Helsinki
        Athens Istanbul Moscow Kyiv Munich Hamburg Frankfurt Zurich Geneva Milan Venice Florence Naples
        Barcelona Seville Valencia Lyon Marseille Tokyo Kyoto Osaka Beijing Seoul Bangkok Delhi Mumbai
        Bangalore Kolkata Karachi Dubai Cairo Jerusalem Tehran Baghdad Nairobi Lagos Johannesburg Sydney
        Melbourne Brisbane Perth Adelaide Canberra Auckland Toronto Montreal Vancouver Ottawa Calgary
        Chicago Boston Seattle Denver Dallas Houston Atlanta Miami Orlando Philadelphia Pittsburgh Detroit
        Cleveland Baltimore Minneapolis Nashville Memphis Portland Sacramento Hollywood Manhattan
        Brooklyn Washington Honolulu Havana Santiago Bogota Jakarta Hanoi Taipei

        Alabama Alaska Arizona Arkansas California Colorado Connecticut Delaware Florida Hawaii Idaho
        Illinois Indiana Iowa Kansas Kentucky Louisiana Maine Maryland Massachusetts Michigan Minnesota
        Mississippi Missouri Montana Nebraska Nevada Ohio Oklahoma Oregon Pennsylvania Tennessee Texas Utah
        Vermont Virginia Wisconsin Wyoming Ontario Quebec Alberta

        Aaron Adam Adrian Aidan Alan Albert Alex Alexander Alfred Alfie Ali Alistair Andrew Andy Angus
        Anthony Antonio Archie Arthur Austin Barry Benjamin Bernard Bradley Brandon Brendan
        Bruce Bryan Caleb Callum Calvin Cameron Carl Carlos Charles Charlie Chris Christopher Claude Colin
        Connor Craig Daniel Danny Darren David Declan Dennis Derek Dominic Donald Douglas Duncan
        Dylan Edward Edwin Elijah Elliot Eric Ethan Evan Felix Francis Freddie Frederick Gabriel
        Gareth Gary Gavin Geoffrey George Gerald Gordon Greg Gregory Hamish Harold Harvey Henry Howard
        Hugo Ian Isaac Ivan Jacob James Jamie Jason Jeff Jeffrey Jeremy Jerome Jesse Joel
        Johnny Jonathan Jose Joseph Joshua Juan Julian Keith Kenneth Kevin Kieran Kyle
        Larry Lawrence Leo Leonard Lewis Liam Logan Louis Lucas Luis Malcolm Marcus Martin Matthew
        Michael Miguel Nathan Nathaniel Neil Nicholas Nigel Noah Oliver Omar Oscar Pablo Patrick
        Paul Pedro Pete Phil Philip Pierre Raymond Richard Robert Rory Ronald Ross Rupert Russell Ryan
        Samuel Scott Sean Sebastian Shane Simon Stephen Steve Steven Stuart Theodore Thomas Timothy
        Toby Todd Trevor Tyler Vincent Walter Wayne William Zachary

        Abigail Alice Alison Amanda Amelia Andrea Angela Anna Anne Annie Ava Barbara Beatrice Becky Bella
        Beth Bethany Brenda Bridget Caitlin Camilla Caroline Catherine Charlotte Chelsea Chloe Christina
        Christine Claire Clara Claudia Danielle Deborah Diana Diane Dorothy Eleanor Elena Elizabeth
        Ella Ellie Emily Emma Evelyn Fiona Frances Gemma Gillian Gloria Hannah Harriet Helen Imogen Ingrid
        Isabel Isabella Isla Jacqueline Jane Janet Jennifer Jenny Jessica Joan Joanna Josephine Joyce
        Judith Julia Julie Karen Katherine Kathryn Katie Kelly Kimberly Laura Lauren Leah Lisa
        Lorraine Louise Lucy Lydia Madeline Margaret Maria Marie Martha Mary Megan Melanie Melissa Mia
        Michelle Monica Nancy Naomi Natalie Nicola Nicole Nina Olivia Paula Pauline Phoebe Priya
        Rachel Rebecca Rosie Ruth Samantha Sandra Sara Sarah Sharon Sofia Sophia Sophie Stephanie Susan
        Tanya Teresa Tracy Valerie Vanessa Victoria Wendy Zoe
    """
}
