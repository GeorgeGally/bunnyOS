package com.bunnyos.location

/**
 * The places the globe can show, written by hand from public geography: every country, the continents, oceans and big
 * regions, large and famous islands, and well-known cities. Never anything smaller than a town. Degrees to about a tenth.
 *
 * A line is `name | latitude | longitude | where it is | other ways to say it`. A name that starts with "the" is spoken with
 * it and shown without. "Where it is" completes "... is a country in"; after an `=` it is the whole of what is said instead.
 */
internal object PlaceTable {
    const val CONTINENTS = """
Africa|2|20|=is a continent with lions and elephants
Antarctica|-82|20|=is the icy continent at the bottom of the world|antartica,antarctic
Asia|42|88|=is the biggest continent in the world
Europe|50|15|=is a continent with lots of countries
North America|45|-100|=is a continent with bears and big forests|america north
South America|-15|-60|=is a continent with a giant rainforest|america south
Oceania|-18|150|=is Australia and lots of islands in the sea|australasia
"""

    const val REGIONS = """
the Pacific Ocean|0|-160|=is the biggest ocean in the world|pacific
the Atlantic Ocean|15|-38|=is the big ocean between America and Africa|atlantic
the Indian Ocean|-20|78|=is the warm ocean between Africa and Australia
the Arctic Ocean|84|0|=is the icy ocean at the top of the world
the Southern Ocean|-62|90|=is the cold ocean around Antarctica
the Mediterranean Sea|35.5|18|=is the sea between Europe and Africa|mediterranean
the Caribbean|16|-73|=is a warm sea full of islands|caribbean sea,carribean,caribbean islands
the North Pole|90|0|=is the very top of the world
the South Pole|-90|0|=is the very bottom of the world
the Arctic|75|0|=is the icy top of the world|arctic circle
the Middle East|29|45|=is where Asia meets Africa
Scandinavia|63|15|=is in the north of Europe
Central America|14|-87|=joins North and South America together
Lapland|68|25|=is in the snowy north of Europe, where reindeer live
Siberia|62|105|=is a huge, cold part of Russia
the Sahara Desert|23|10|=is a huge sandy desert in Africa|sahara
the Amazon Rainforest|-4|-63|=is a giant rainforest in South America|amazon,amazon jungle,amazon river,amazon forest
the Himalayas|28.5|84|=are the tallest mountains in the world|himalaya,himalayan mountains
Mount Everest|28|86.9|=is the tallest mountain in the world|everest,mt everest
the Alps|46.5|9.5|=are big snowy mountains in Europe
the Grand Canyon|36.1|-112.1|=is a giant valley in America
the Great Barrier Reef|-18.3|147.7|=is a giant coral reef in Australia|barrier reef
the Nile|26|32.7|=is a very long river in Africa|nile river,river nile
Patagonia|-46|-70|=is at the windy bottom of South America
England|52.5|-1.5|=is a country in the United Kingdom
Scotland|56.8|-4.2|=is a country in the United Kingdom
Wales|52.3|-3.7|=is a country in the United Kingdom
Northern Ireland|54.6|-6.7|=is a country in the United Kingdom
Alaska|64.5|-152|=is the snowy top corner of America
California|37|-120|=is a sunny state in America
Texas|31.5|-99|=is a big state in America
Florida|28|-81.7|=is a sunny state in America
Western Australia|-26|121.5|=is the big west side of Australia
Queensland|-22|144.5|=is a sunny state in Australia
Tibet|31.5|88|=is high up in the mountains of Asia
"""

    const val COUNTRIES = """
Afghanistan|33.9|67.7|Asia
Albania|41.2|20.2|Europe
Algeria|28|2.6|Africa
Andorra|42.5|1.5|Europe
Angola|-12.3|17.5|Africa
Antigua and Barbuda|17.1|-61.8|the Caribbean|antigua,barbuda
Argentina|-35|-65|South America|argentinia
Armenia|40.2|45|Asia
Australia|-25|134|=is a country and a continent, with kangaroos|aussie,oz
Austria|47.6|14.1|Europe
Azerbaijan|40.3|47.7|Asia
the Bahamas|24.5|-76.5|the Caribbean|bahama
Bahrain|26|50.5|the Middle East
Bangladesh|23.8|90.3|Asia
Barbados|13.2|-59.5|the Caribbean
Belarus|53.5|28|Europe
Belgium|50.6|4.6|Europe
Belize|17.2|-88.6|Central America
Benin|9.5|2.3|Africa
Bhutan|27.4|90.4|Asia
Bolivia|-16.7|-64.7|South America
Bosnia and Herzegovina|44.2|17.8|Europe|bosnia
Botswana|-22.2|23.8|Africa
Brazil|-10.5|-53|South America|brasil
Brunei|4.5|114.6|Asia
Bulgaria|42.8|25.2|Europe
Burkina Faso|12.3|-1.7|Africa
Burundi|-3.4|29.9|Africa
Cambodia|12.6|105|Asia
Cameroon|5.7|12.7|Africa|cameroun
Canada|58|-104|North America
Cape Verde|15.1|-23.7|=is a country of islands near Africa|cabo verde
the Central African Republic|6.6|20.5|Africa
Chad|15.4|18.7|Africa
Chile|-33|-71|South America
China|35.5|103.5|Asia
Colombia|3.9|-73.1|South America|columbia
Comoros|-11.9|43.7|=is a country of islands near Africa
the Republic of the Congo|-0.8|15.2|Africa|congo brazzaville
the Democratic Republic of the Congo|-2.9|23.6|Africa|congo,dr congo,drc
Costa Rica|9.9|-84.1|Central America
Croatia|45.2|15.9|Europe
Cuba|21.8|-79|the Caribbean
Cyprus|35|33.2|=is an island country in the Mediterranean Sea
the Czech Republic|49.8|15.5|Europe|czechia
Denmark|56|9.5|Europe
Djibouti|11.8|42.6|Africa
Dominica|15.4|-61.4|the Caribbean
the Dominican Republic|18.9|-70.5|the Caribbean
East Timor|-8.8|125.9|Asia|timor leste,timor
Ecuador|-1.4|-78.4|South America|equador
Egypt|26.6|29.9|Africa
El Salvador|13.7|-88.9|Central America|salvador
Equatorial Guinea|1.7|10.3|Africa
Eritrea|15.4|38.8|Africa
Estonia|58.7|25.5|Europe
Eswatini|-26.6|31.5|Africa|swaziland
Ethiopia|8.6|39.6|Africa
Fiji|-17.8|178|=is a country of islands in the Pacific Ocean|fiji islands
Finland|64.3|26.3|Europe
France|46.6|2.5|Europe
Gabon|-0.6|11.8|Africa
the Gambia|13.4|-15.4|Africa
Georgia|42.2|43.5|=is a country where Europe meets Asia
Germany|51.1|10.4|Europe
Ghana|7.9|-1.2|Africa
Greece|39.1|22.4|Europe
Grenada|12.1|-61.7|the Caribbean
Guatemala|15.7|-90.4|Central America
Guinea|10.4|-10.9|Africa
Guinea-Bissau|12|-15|Africa
Guyana|4.8|-58.9|South America
Haiti|18.9|-72.7|the Caribbean
Honduras|14.8|-86.6|Central America
Hungary|47.2|19.4|Europe
Iceland|64.9|-18.6|=is a snowy island country with volcanoes
India|22.5|79|Asia
Indonesia|-2.2|117.3|Asia
Iran|32.6|54.3|the Middle East
Iraq|33|43.7|the Middle East
Ireland|53.2|-8.1|Europe|eire
Israel|31.4|35|the Middle East
Italy|42.8|12.1|Europe
Ivory Coast|7.6|-5.6|Africa|cote divoire
Jamaica|18.1|-77.3|the Caribbean
Japan|36.5|138|Asia
Jordan|31.2|36.8|the Middle East
Kazakhstan|48.2|67.3|Asia
Kenya|0.6|37.8|Africa
Kiribati|1.9|-157.4|=is a country of islands in the Pacific Ocean
Kosovo|42.6|20.9|=is in Europe
Kuwait|29.3|47.6|the Middle East
Kyrgyzstan|41.5|74.6|Asia
Laos|18.5|103.8|Asia
Latvia|56.9|24.9|Europe
Lebanon|33.9|35.9|the Middle East
Lesotho|-29.6|28.2|Africa
Liberia|6.5|-9.3|Africa
Libya|27|18|Africa
Liechtenstein|47.1|9.5|Europe
Lithuania|55.3|23.9|Europe
Luxembourg|49.8|6.1|Europe
Madagascar|-19.4|46.7|=is a big island country near Africa, where lemurs live
Malawi|-13.2|34.3|Africa
Malaysia|4|102|Asia
the Maldives|3.7|73.2|=is a country of tiny islands in the Indian Ocean|maldive islands,maldive
Mali|17.3|-3.5|Africa
Malta|35.9|14.4|=is an island country in the Mediterranean Sea
the Marshall Islands|7.1|171.2|=is a country of islands in the Pacific Ocean
Mauritania|20.3|-10.3|Africa
Mauritius|-20.3|57.6|=is an island country in the Indian Ocean
Mexico|23.9|-102.5|North America
Micronesia|6.9|158.2|=is a country of islands in the Pacific Ocean
Moldova|47.2|28.5|Europe
Monaco|43.7|7.4|=is a tiny country by the sea in Europe
Mongolia|46.8|103.1|Asia
Montenegro|42.8|19.2|Europe
Morocco|31.9|-6.3|Africa
Mozambique|-17.3|35.5|Africa
Myanmar|21.2|96.5|Asia|burma
Namibia|-22.1|17.2|Africa
Nauru|-0.5|166.9|=is a tiny island country in the Pacific Ocean
Nepal|28.3|83.9|Asia
the Netherlands|52.2|5.3|Europe|holland
New Zealand|-41.8|172.5|=is an island country near Australia, where kiwis live|aotearoa
Nicaragua|12.8|-85|Central America
Niger|17.4|9.4|Africa
Nigeria|9.6|8.1|Africa
North Korea|40.2|127.2|Asia
North Macedonia|41.6|21.7|Europe|macedonia
Norway|61.5|9|Europe
Oman|20.6|56.1|the Middle East
Pakistan|30|69.4|Asia
Palau|7.5|134.6|=is a country of islands in the Pacific Ocean
Palestine|31.9|35.2|=is in the Middle East
Panama|8.5|-80.1|Central America
Papua New Guinea|-6.5|145.2|=is an island country near Australia|png
Paraguay|-23.2|-58.4|South America
Peru|-9.2|-74.4|South America
the Philippines|12|122.9|Asia|philippine islands,philippine,phillipines
Poland|52.1|19.4|Europe
Portugal|39.6|-8.5|Europe
Qatar|25.3|51.2|the Middle East
Romania|45.9|25|Europe
Russia|61|96|=is the biggest country in the world
Rwanda|-2|29.9|Africa
Saint Kitts and Nevis|17.3|-62.7|the Caribbean|st kitts
Saint Lucia|13.9|-61|the Caribbean
Saint Vincent and the Grenadines|13.2|-61.2|the Caribbean|st vincent
Samoa|-13.7|-172.4|=is an island country in the Pacific Ocean
San Marino|43.9|12.5|=is a tiny country inside Italy
Sao Tome and Principe|0.4|6.7|Africa|sao tome
Saudi Arabia|24.1|44.5|the Middle East|saudi
Senegal|14.4|-14.5|Africa
Serbia|44.2|20.8|Europe
the Seychelles|-4.7|55.5|=is a country of islands in the Indian Ocean
Sierra Leone|8.6|-11.8|Africa
Singapore|1.4|103.8|=is a city and a country in Asia
Slovakia|48.7|19.5|Europe
Slovenia|46.1|14.8|Europe
the Solomon Islands|-9|159.6|=is a country of islands in the Pacific Ocean
Somalia|5.2|46.2|Africa
South Africa|-29|25.1|=is the country at the bottom of Africa
South Korea|36.4|127.9|Asia|korea
South Sudan|7.3|30.2|Africa
Spain|40.2|-3.6|Europe
Sri Lanka|7.7|80.7|=is an island country near India|ceylon
Sudan|16|30|Africa
Suriname|4.1|-55.9|South America
Sweden|62.8|16.7|Europe
Switzerland|46.8|8.2|Europe
Syria|35|38.5|the Middle East
Taiwan|23.8|121|=is an island in Asia
Tajikistan|38.5|71|Asia
Tanzania|-6.3|34.8|Africa
Thailand|15.1|101|Asia
Togo|8.5|1|Africa
Tonga|-21.2|-175.2|=is an island country in the Pacific Ocean
Trinidad and Tobago|10.5|-61.3|the Caribbean|trinidad,tobago
Tunisia|34.1|9.6|Africa
Turkey|39.1|35.2|=is a country where Europe meets Asia|turkiye
Turkmenistan|39.1|59.4|Asia
Tuvalu|-8.5|179.2|=is a tiny island country in the Pacific Ocean
Uganda|1.3|32.4|Africa
Ukraine|49|31.4|Europe
the United Arab Emirates|23.9|54.3|the Middle East|uae,emirates
the United Kingdom|54|-2.5|Europe|uk,britain,great britain
the United States|39.5|-98.5|North America|usa,america,united states of america,united states america,states
Uruguay|-32.8|-56|South America
Uzbekistan|41.8|63.1|Asia
Vanuatu|-16.2|167.7|=is a country of islands in the Pacific Ocean
Vatican City|41.9|12.5|=is the smallest country in the world|vatican
Venezuela|7.1|-66.2|South America
Vietnam|16|107.8|Asia
Yemen|15.9|47.6|the Middle East
Zambia|-13.5|27.8|Africa
Zimbabwe|-19|29.9|Africa
"""

    const val ISLANDS = """
Bali|-8.4|115.2|Indonesia|bally,barley,bar lee,balli
Java|-7.4|110|Indonesia
Sumatra|-0.6|101.5|Indonesia
Sulawesi|-2|120.5|Indonesia
Lombok|-8.6|116.3|Indonesia
Borneo|0.9|114|Asia
New Guinea|-5|140|=is a big island near Australia
Greenland|72|-41|=is the biggest island in the world, and very icy
Hawaii|20.6|-157|=is a group of sunny islands in the Pacific Ocean|hawaii islands,hawaiian islands,hawai
Tasmania|-42|146.6|Australia
Phuket|7.9|98.3|Thailand|pooket
Sicily|37.6|14.1|Italy
Sardinia|40.1|9|Italy
Corsica|42.2|9.1|France
Crete|35.2|24.9|Greece
Santorini|36.4|25.4|Greece
Majorca|39.6|2.9|Spain|mallorca
Ibiza|39|1.4|Spain
Tenerife|28.3|-16.6|Spain
the Canary Islands|28.3|-15.8|=is a group of sunny Spanish islands|canaries
Madeira|32.7|-17|Portugal
the Azores|38|-27|=is a group of islands in the Atlantic Ocean
Zanzibar|-6.1|39.3|Tanzania
Reunion|-21.1|55.5|the Indian Ocean|reunion island
Puerto Rico|18.2|-66.4|the Caribbean
Bermuda|32.3|-64.8|the Atlantic Ocean
Aruba|12.5|-70|the Caribbean
Tahiti|-17.6|-149.4|the Pacific Ocean
Bora Bora|-16.5|-151.7|the Pacific Ocean|bora
New Caledonia|-21.3|165.5|the Pacific Ocean
Guam|13.4|144.8|the Pacific Ocean
Easter Island|-27.1|-109.4|the Pacific Ocean
the Galapagos Islands|-0.7|-90.5|=is a group of islands where giant tortoises live|galapagos
the Falkland Islands|-51.7|-59.5|=is a group of islands with lots of penguins|falklands
Okinawa|26.5|128|Japan
Hokkaido|43.4|142.8|Japan
Baffin Island|68|-72|Canada
Svalbard|78.5|18|=is a group of snowy islands where polar bears live
the Isle of Man|54.2|-4.5|the sea next to England
"""

    const val CITIES = """
London|51.5|-0.1|England
Manchester|53.5|-2.2|England
Liverpool|53.4|-3|England
Birmingham|52.5|-1.9|England
Edinburgh|56|-3.2|Scotland|edinboro,edinbrough
Glasgow|55.9|-4.3|Scotland
Cardiff|51.5|-3.2|Wales
Belfast|54.6|-5.9|Northern Ireland
Dublin|53.3|-6.3|Ireland
Paris|48.9|2.4|France
Lyon|45.8|4.8|France|lyons
Marseille|43.3|5.4|France|marseilles
Madrid|40.4|-3.7|Spain
Barcelona|41.4|2.2|Spain
Seville|37.4|-6|Spain|sevilla
Valencia|39.5|-0.4|Spain
Lisbon|38.7|-9.1|Portugal|lisboa
Porto|41.1|-8.6|Portugal
Rome|41.9|12.5|Italy|roma
Milan|45.5|9.2|Italy|milano
Venice|45.4|12.3|Italy|venezia
Florence|43.8|11.3|Italy|firenze
Naples|40.9|14.3|Italy|napoli
Athens|38|23.7|Greece
Berlin|52.5|13.4|Germany
Munich|48.1|11.6|Germany|munchen
Hamburg|53.6|10|Germany
Frankfurt|50.1|8.7|Germany
Cologne|50.9|7|Germany|koln
Amsterdam|52.4|4.9|the Netherlands
Rotterdam|51.9|4.5|the Netherlands
Brussels|50.8|4.4|Belgium|brussel
Vienna|48.2|16.4|Austria|wien
Zurich|47.4|8.5|Switzerland
Geneva|46.2|6.1|Switzerland
Copenhagen|55.7|12.6|Denmark
Stockholm|59.3|18.1|Sweden
Oslo|59.9|10.8|Norway
Helsinki|60.2|24.9|Finland
Reykjavik|64.1|-21.9|Iceland|reykavik
Warsaw|52.2|21|Poland
Krakow|50.1|19.9|Poland|cracow
Prague|50.1|14.4|the Czech Republic|praha
Budapest|47.5|19|Hungary
Bucharest|44.4|26.1|Romania
Sofia|42.7|23.3|Bulgaria
Belgrade|44.8|20.5|Serbia
Zagreb|45.8|16|Croatia
Dubrovnik|42.6|18.1|Croatia
Kyiv|50.5|30.5|Ukraine|kiev
Riga|56.9|24.1|Latvia
Tallinn|59.4|24.8|Estonia
Vilnius|54.7|25.3|Lithuania
Moscow|55.8|37.6|Russia
Saint Petersburg|59.9|30.3|Russia
Vladivostok|43.1|131.9|Russia
Istanbul|41|29|Turkey
Ankara|39.9|32.9|Turkey
Cairo|30|31.2|Egypt
Alexandria|31.2|29.9|Egypt
Casablanca|33.6|-7.6|Morocco
Marrakesh|31.6|-8|Morocco|marrakech
Tunis|36.8|10.2|Tunisia
Lagos|6.5|3.4|Nigeria
Accra|5.6|-0.2|Ghana
Dakar|14.7|-17.5|Senegal
Timbuktu|16.8|-3|Mali|timbuctoo,timbuktoo
Nairobi|-1.3|36.8|Kenya
Addis Ababa|9|38.8|Ethiopia
Kampala|0.3|32.6|Uganda
Kinshasa|-4.3|15.3|the Democratic Republic of the Congo
Cape Town|-33.9|18.4|South Africa
Johannesburg|-26.2|28|South Africa
Durban|-29.9|31|South Africa
Jerusalem|31.8|35.2|the Middle East
Tel Aviv|32.1|34.8|Israel
Beirut|33.9|35.5|Lebanon
Amman|31.9|35.9|Jordan
Baghdad|33.3|44.4|Iraq
Tehran|35.7|51.4|Iran
Mecca|21.4|39.8|Saudi Arabia|makkah
Riyadh|24.7|46.7|Saudi Arabia
Dubai|25.2|55.3|the United Arab Emirates
Abu Dhabi|24.5|54.4|the United Arab Emirates
Doha|25.3|51.5|Qatar
Muscat|23.6|58.4|Oman
Karachi|24.9|67|Pakistan
Lahore|31.5|74.3|Pakistan
Islamabad|33.7|73.1|Pakistan
Kabul|34.5|69.2|Afghanistan
Delhi|28.6|77.2|India|new delhi
Mumbai|19.1|72.9|India|bombay
Bangalore|13|77.6|India|bengaluru
Chennai|13.1|80.3|India|madras
Kolkata|22.6|88.4|India|calcutta
Kathmandu|27.7|85.3|Nepal|katmandu
Dhaka|23.8|90.4|Bangladesh
Colombo|6.9|79.9|Sri Lanka
Yangon|16.8|96.2|Myanmar|rangoon
Bangkok|13.8|100.5|Thailand
Chiang Mai|18.8|99|Thailand
Phnom Penh|11.6|104.9|Cambodia
Hanoi|21|105.8|Vietnam
Ho Chi Minh City|10.8|106.7|Vietnam|ho chi minh,saigon
Kuala Lumpur|3.1|101.7|Malaysia
Jakarta|-6.2|106.8|Indonesia
Denpasar|-8.7|115.2|Bali
Ubud|-8.5|115.3|=is a town in Bali|ubood
Surabaya|-7.3|112.7|Indonesia
Yogyakarta|-7.8|110.4|Indonesia|jogja,jogjakarta
Manila|14.6|121|the Philippines
Hong Kong|22.3|114.2|China
Macau|22.2|113.5|China|macao
Beijing|39.9|116.4|China|peking
Shanghai|31.2|121.5|China
Shenzhen|22.5|114.1|China
Guangzhou|23.1|113.3|China
Taipei|25|121.6|Taiwan
Seoul|37.6|127|South Korea
Busan|35.2|129.1|South Korea
Pyongyang|39|125.8|North Korea
Tokyo|35.7|139.7|Japan
Kyoto|35|135.8|Japan
Osaka|34.7|135.5|Japan
Hiroshima|34.4|132.5|Japan
Sapporo|43.1|141.4|Japan
Ulaanbaatar|47.9|106.9|Mongolia|ulan bator
Sydney|-33.9|151.2|Australia|sidney
Melbourne|-37.8|145|Australia
Brisbane|-27.5|153|Australia
Perth|-32|115.9|Australia
Adelaide|-34.9|138.6|Australia
Darwin|-12.5|130.8|Australia
Canberra|-35.3|149.1|Australia
Hobart|-42.9|147.3|Australia
Cairns|-16.9|145.8|Australia
Auckland|-36.8|174.8|New Zealand
Wellington|-41.3|174.8|New Zealand
Christchurch|-43.5|172.6|New Zealand
Queenstown|-45|168.7|New Zealand
New York|40.7|-74|America|new york city,nyc
Washington|38.9|-77|America|washington dc
Boston|42.4|-71.1|America
Philadelphia|40|-75.2|America
Chicago|41.9|-87.6|America
Detroit|42.3|-83|America
Miami|25.8|-80.2|America
Orlando|28.5|-81.4|America
Atlanta|33.7|-84.4|America
New Orleans|30|-90.1|America
Houston|29.8|-95.4|America
Dallas|32.8|-96.8|America
Denver|39.7|-105|America
Las Vegas|36.2|-115.1|America|vegas
Los Angeles|34.1|-118.2|America|hollywood
San Francisco|37.8|-122.4|America
San Diego|32.7|-117.2|America
Seattle|47.6|-122.3|America
Honolulu|21.3|-157.9|Hawaii
Toronto|43.7|-79.4|Canada
Montreal|45.5|-73.6|Canada
Vancouver|49.3|-123.1|Canada
Ottawa|45.4|-75.7|Canada
Quebec|46.8|-71.2|Canada|quebec city
Calgary|51|-114.1|Canada
Mexico City|19.4|-99.1|Mexico
Cancun|21.2|-86.9|Mexico
Havana|23.1|-82.4|Cuba
Kingston|18|-76.8|Jamaica
Bogota|4.7|-74.1|Colombia
Quito|-0.2|-78.5|Ecuador
Lima|-12|-77|Peru
Cusco|-13.5|-72|Peru|cuzco
Machu Picchu|-13.2|-72.5|=is a very old city high in the mountains of Peru|machu pichu
Caracas|10.5|-66.9|Venezuela
La Paz|-16.5|-68.1|Bolivia
Santiago|-33.4|-70.7|Chile
Buenos Aires|-34.6|-58.4|Argentina
Montevideo|-34.9|-56.2|Uruguay
Rio de Janeiro|-22.9|-43.2|Brazil|rio
Sao Paulo|-23.6|-46.6|Brazil
Brasilia|-15.8|-47.9|Brazil
Ushuaia|-54.8|-68.3|Argentina
"""
}
