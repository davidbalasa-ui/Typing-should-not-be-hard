package com.typebetter.personal

/**
 * English words that are written with a capital wherever they stand: days, months, holidays, common first
 * names, countries, nationalities and languages, continents, big cities and US states (audit A1-03).
 *
 * The bundled English dictionary (`en.json`) stores every word in lower case, so "monday", "london" and
 * "david" were never capitalised. This list is what says they should be. The keyboard asks it at Space
 * and for a glided word, in English only, the way it asks about the lone pronoun `i`.
 *
 * **What is left out on purpose.** A word is here only when its lower-case spelling is not an everyday
 * English word of its own. So `may`, `march`, `will`, `mark`, `bill`, `rose`, `grace`, `turkey`, `polish`,
 * `nice`, `reading`, `jack`, `frank`, `summer`, `amber` and many more are not, and neither is anything
 * written in lower case in ordinary use (`cologne`, `manila`, `champagne`, `graham`, `roger`). When in
 * doubt a word stays out: a wrong capital is worse than a missing one, because the user has to notice it
 * and take it back. Spellings with inner capitals (`iPhone`) and brand names are not here either, and nor
 * are a few that a slip of one key makes out of a much commoner word (`mali` for mail, `oman` for woman).
 *
 * Plain data and one lookup, built on first use (a few hundred short strings): nothing on the typing path
 * beyond a hash lookup.
 */
object ProperNouns {
    /** The capitalised form of [word], or null: only for a word typed entirely in lower case that is on the list. */
    fun capitalised(word: String): String? {
        val spelled = byKey[word] ?: return null
        return spelled.takeIf { it != word }
    }

    /** Every entry, in its written form. For tests and for the list's own checks. */
    val all: List<String> by lazy { ENTRIES.split(WHITESPACE).filter { it.isNotEmpty() } }

    private val byKey: Map<String, String> by lazy { all.associateBy { it.lowercase(java.util.Locale.ROOT) } }

    private val WHITESPACE = Regex("\\s+")

    private const val ENTRIES = """
        Monday Tuesday Wednesday Thursday Friday Saturday Sunday
        January February April June July August September October November December
        Christmas Easter Halloween Thanksgiving Hanukkah Ramadan Diwali Passover

        Africa Antarctica Asia Australia Europe America Americas Scandinavia Caribbean Mediterranean Atlantic

        Afghanistan Albania Algeria Andorra Angola Argentina Armenia Austria Azerbaijan Bahamas Bahrain
        Bangladesh Barbados Belarus Belgium Belize Bhutan Bolivia Bosnia Botswana Brazil Britain Brunei
        Bulgaria Burundi Cambodia Cameroon Canada China Colombia Congo Croatia Cuba Cyprus Czechia Denmark
        Ecuador Egypt England Eritrea Estonia Ethiopia Fiji Finland France Gabon Gambia Georgia Germany
        Ghana Greece Guatemala Guyana Haiti Honduras Hungary Iceland India Indonesia Iran Iraq Ireland
        Israel Italy Jamaica Japan Jordan Kazakhstan Kenya Kosovo Kuwait Kyrgyzstan Laos Latvia Lebanon
        Lesotho Liberia Libya Liechtenstein Lithuania Luxembourg Madagascar Malawi Malaysia Maldives
        Malta Mauritania Mauritius Mexico Moldova Monaco Mongolia Montenegro Morocco Mozambique Myanmar
        Namibia Nepal Netherlands Nicaragua Nigeria Norway Pakistan Palestine Paraguay Peru Philippines
        Poland Portugal Qatar Romania Russia Rwanda Samoa Scotland Senegal Serbia Seychelles Singapore
        Slovakia Slovenia Somalia Spain Sudan Suriname Sweden Switzerland Syria Taiwan Tajikistan Tanzania
        Thailand Tunisia Turkmenistan Uganda Ukraine Uruguay Uzbekistan Venezuela Vietnam Wales Yemen
        Zambia Zimbabwe USA UK

        American British English French German Spanish Italian Portuguese Dutch Swedish Norwegian Danish
        Finnish Russian Ukrainian Chinese Japanese Korean Indian Pakistani Arabic Arab Hebrew Greek Turkish
        Irish Scottish Welsh Canadian Australian Mexican Brazilian Argentinian Egyptian Israeli Iranian
        Iraqi Vietnamese Thai Filipino Indonesian Malaysian Nigerian Kenyan African European Asian Hindi
        Urdu Bengali Punjabi Swahili Latin Hungarian Czech Slovak Romanian Bulgarian Serbian Croatian
        Austrian Swiss Belgian Icelandic Cantonese Persian Scandinavian Hispanic Latino Jewish Muslim
        Islam Islamic Hindu Buddhist Buddhism Christianity Judaism Sikh

        London Paris Berlin Madrid Rome Amsterdam Brussels Vienna Prague Budapest Warsaw Lisbon Dublin
        Edinburgh Glasgow Manchester Liverpool Birmingham Leeds Sheffield Bristol Cardiff Belfast Oxford
        Cambridge Brighton Newcastle Nottingham Leicester Southampton Stockholm Oslo Copenhagen Helsinki
        Athens Istanbul Moscow Kyiv Munich Hamburg Frankfurt Zurich Geneva Milan Venice Florence Naples
        Barcelona Seville Valencia Lyon Marseille Tokyo Kyoto Osaka Beijing Seoul Bangkok Delhi Mumbai
        Bangalore Kolkata Karachi Dubai Cairo Jerusalem Tehran Baghdad Nairobi Lagos Johannesburg Sydney
        Melbourne Brisbane Perth Adelaide Canberra Auckland Toronto Montreal Vancouver Ottawa Calgary
        Chicago Boston Seattle Denver Dallas Houston Atlanta Miami Orlando Philadelphia Pittsburgh Detroit
        Cleveland Baltimore Minneapolis Nashville Memphis Portland Sacramento Vegas Hollywood Manhattan
        Brooklyn Washington Honolulu Havana Santiago Bogota Jakarta Hanoi Taipei

        Alabama Alaska Arizona Arkansas California Colorado Connecticut Delaware Florida Hawaii Idaho
        Illinois Indiana Iowa Kansas Kentucky Louisiana Maine Maryland Massachusetts Michigan Minnesota
        Mississippi Missouri Montana Nebraska Nevada Ohio Oklahoma Oregon Pennsylvania Tennessee Texas Utah
        Vermont Virginia Wisconsin Wyoming Ontario Quebec Alberta

        Aaron Adam Adrian Aidan Alan Albert Alex Alexander Alfred Alfie Ali Alistair Andrew Andy Angus
        Anthony Antonio Archie Arthur Austin Barry Ben Benjamin Bernard Brad Bradley Brandon Brendan Brian
        Bruce Bryan Caleb Callum Calvin Cameron Carl Carlos Charles Charlie Chris Christopher Claude Colin
        Connor Craig Daniel Danny Darren Dave David Declan Dennis Derek Diego Dominic Donald Douglas Duncan
        Dylan Edward Edwin Elijah Elliot Eric Ethan Evan Felix Francis Fred Freddie Frederick Gabriel
        Gareth Gary Gavin Geoffrey George Gerald Gordon Greg Gregory Hamish Harold Harry Harvey Henry Howard
        Hugh Hugo Ian Isaac Ivan Jacob Jake James Jamie Jason Jeff Jeffrey Jeremy Jerome Jesse Jim Joe Joel
        John Johnny Jonathan Jose Joseph Josh Joshua Juan Julian Justin Keith Kenneth Kevin Kieran Kyle
        Larry Lawrence Leo Leonard Lewis Liam Logan Louis Lucas Luis Luke Malcolm Marcus Martin Matthew
        Michael Miguel Mike Nathan Nathaniel Neil Nicholas Nigel Noah Oliver Omar Oscar Owen Pablo Patrick
        Paul Pedro Pete Peter Phil Philip Pierre Raymond Richard Robert Rory Ronald Ross Rupert Russell Ryan
        Sam Samuel Scott Sean Sebastian Shane Simon Stephen Steve Steven Stuart Theodore Thomas Tim Timothy
        Toby Todd Tom Tony Trevor Tyler Vincent Walter Wayne William Zachary

        Abigail Alice Alison Amanda Amelia Amy Andrea Angela Anna Anne Annie Ava Barbara Beatrice Becky Bella
        Beth Bethany Brenda Bridget Caitlin Camilla Caroline Catherine Charlotte Chelsea Chloe Christina
        Christine Claire Clara Claudia Danielle Deborah Diana Diane Donna Dorothy Eleanor Elena Elizabeth
        Ella Ellie Emily Emma Evelyn Fiona Frances Gemma Gillian Gloria Hannah Harriet Helen Imogen Ingrid
        Isabel Isabella Isla Jacqueline Jane Janet Jennifer Jenny Jessica Joan Joanna Josephine Joyce
        Judith Julia Julie Karen Kate Katherine Kathryn Katie Kelly Kimberly Laura Lauren Leah Linda Lisa
        Lorraine Louise Lucy Lydia Madeline Margaret Maria Marie Martha Mary Megan Melanie Melissa Mia
        Michelle Monica Nancy Naomi Natalie Nicola Nicole Nina Olivia Paula Pauline Phoebe Priya
        Rachel Rebecca Rosie Ruth Samantha Sandra Sara Sarah Sharon Sofia Sophia Sophie Stephanie Susan
        Tanya Teresa Tracy Valerie Vanessa Victoria Wendy Zoe
    """
}
