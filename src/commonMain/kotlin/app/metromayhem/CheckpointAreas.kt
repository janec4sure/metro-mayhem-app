package app.metromayhem

import kotlin.math.*

/** Borough boundaries from GLA housinginlondon_coverart (OGL v2).
 * Landmark names and coordinates from the bundled London station data.
 */
object CheckpointAreas {
    private val landmarks:List<Triple<String,Double,Double>> by lazy {
        val names="""940GZZDLABR|Abbey Road
910GABWDXR|Abbey Wood
910GACTONML|Acton Main Line
940GZZLUACT|Acton Town
940GZZLUALD|Aldgate
940GZZLUADE|Aldgate East
940GZZDLALL|All Saints
940GZZLUALP|Alperton
940GZZLUAMS|Amersham
940GZZLUAGL|Angel
940GZZLUACY|Archway
940GZZLUASG|Arnos Grove
940GZZLUASL|Arsenal
940GZZLUBST|Baker Street
940GZZLUBLM|Balham
940GZZLUBNK|Bank
940GZZDLBNK|Bank
940GZZLUBBN|Barbican
940GZZLUBKG|Barking
940GZZLUBKE|Barkingside
940GZZLUBSC|Barons Court
940GZZBPSUST|Battersea Power
940GZZLUBWT|Bayswater
940GZZDLBEC|Beckton
940GZZDLBPK|Beckton Park
940GZZLUBEC|Becontree
940GZZLUBZP|Belsize Park
940GZZLUBMY|Bermondsey
940GZZLUBLG|Bethnal Green
940GZZLUBKF|Blackfriars
940GZZLUBLR|Blackhorse Road
940GZZDLBLA|Blackwall
940GZZLUBND|Bond Street
910GBONDST|Bond Street
940GZZLUBOR|Borough
940GZZLUBOS|Boston Manor
940GZZLUBDS|Bounds Green
940GZZDLBOW|Bow Church
940GZZLUBWR|Bow Road
940GZZLUBTX|Brent Cross
910GBRTWOOD|Brentwood
940GZZLUBXN|Brixton
940GZZLUBBB|Bromley-by-Bow
940GZZLUBKH|Buckhurst Hill
910GBNHAM|Burnham (Berks)
940GZZLUBTK|Burnt Oak
940GZZLUCAR|Caledonian Road
940GZZLUCTN|Camden Town
940GZZLUCWR|Canada Water
940GZZLUCYF|Canary Wharf
940GZZDLCAN|Canary Wharf
910GCANWHRF|Canary Wharf
940GZZLUCGT|Canning Town
940GZZDLCGT|Canning Town
940GZZLUCST|Cannon Street
940GZZLUCPK|Canons Park
910GCHDWLHT|Chadwell Heath
940GZZLUCAL|Chalfont & Latimer
940GZZLUCFM|Chalk Farm
940GZZLUCHL|Chancery Lane
940GZZLUCHX|Charing Cross
940GZZLUCSM|Chesham
940GZZLUCWL|Chigwell
940GZZLUCWP|Chiswick Park
940GZZLUCYD|Chorleywood
940GZZLUCPC|Clapham Common
940GZZLUCPN|Clapham North
940GZZLUCPS|Clapham South
940GZZLUCKS|Cockfosters
940GZZLUCND|Colindale
940GZZLUCSD|Colliers Wood
940GZZLUCGN|Covent Garden
940GZZDLCLA|Crossharbour
940GZZLUCXY|Croxley
910GCUSTMHS|Custom House
940GZZDLCUS|Custom House (for ExCel)
940GZZDLCUT|Cutty Sark (for Maritime Greenwich)
940GZZDLCYP|Cyprus
940GZZLUDGE|Dagenham East
940GZZLUDGY|Dagenham Heathway
940GZZLUDBN|Debden
940GZZDLDEP|Deptford Bridge
940GZZDLDEV|Devons Road
940GZZLUDOH|Dollis Hill
940GZZLUEBY|Ealing Broadway
910GEALINGB|Ealing Broadway
940GZZLUECM|Ealing Common
940GZZLUECT|Earl's Court
940GZZLUEAN|East Acton
940GZZLUEFY|East Finchley
940GZZLUEHM|East Ham
940GZZDLEIN|East India
940GZZLUEPY|East Putney
940GZZLUEAE|Eastcote
940GZZLUEGW|Edgware
940GZZLUERB|Edgware Road (Bakerloo)
940GZZLUERC|Edgware Road (Circle Line)
940GZZLUEAC|Elephant & Castle
940GZZLUEPK|Elm Park
940GZZDLELV|Elverson Road
940GZZLUEMB|Embankment
940GZZLUEPG|Epping
940GZZLUEUS|Euston
940GZZLUESQ|Euston Square
940GZZLUFLP|Fairlop
940GZZLUFCN|Farringdon
910GFRNDXR|Farringdon
940GZZLUFYC|Finchley Central
940GZZLUFYR|Finchley Road
940GZZLUFPK|Finsbury Park
910GFRSTGT|Forest Gate
940GZZLUFBY|Fulham Broadway
940GZZDLGAL|Gallions Reach
940GZZLUGTH|Gants Hill
910GGIDEAPK|Gidea Park
940GZZLUGTR|Gloucester Road
940GZZLUGGN|Golders Green
940GZZLUGHK|Goldhawk Road
940GZZLUGDG|Goodge Street
910GGODMAYS|Goodmayes
940GZZLUGGH|Grange Hill
940GZZLUGPS|Great Portland Street
940GZZLUGPK|Green Park
940GZZLUGFD|Greenford
940GZZDLGRE|Greenwich
940GZZLUGBY|Gunnersbury
940GZZLUHLT|Hainault
940GZZLUHSD|Hammersmith (Dist&Picc Line)
940GZZLUHSC|Hammersmith (H&C Line)
940GZZLUHTD|Hampstead
940GZZLUHGR|Hanger Lane
910GHANWELL|Hanwell
940GZZLUHSN|Harlesden
910GHRLDWOD|Harold Wood
940GZZLUHAW|Harrow & Wealdstone
940GZZLUHOH|Harrow-on-the-Hill
940GZZLUHNX|Hatton Cross
910GHAYESAH|Hayes & Harlington
940GZZLUHR4|Heathrow Terminal 4
910GHTRWTM4|Heathrow Terminal 4
940GZZLUHR5|Heathrow Terminal 5
910GHTRWTM5|Heathrow Terminal 5
940GZZLUHRC|Heathrow Terminals 2 & 3
910GHTRWAPT|Heathrow Terminals 2 & 3
940GZZLUHCL|Hendon Central
940GZZDLHEQ|Heron Quays
940GZZLUHBT|High Barnet
940GZZLUHSK|High Street Kensington
940GZZLUHAI|Highbury & Islington
940GZZLUHGT|Highgate
940GZZLUHGD|Hillingdon
940GZZLUHBN|Holborn
940GZZLUHPK|Holland Park
940GZZLUHWY|Holloway Road
940GZZLUHCH|Hornchurch
940GZZLUHWC|Hounslow Central
940GZZLUHWE|Hounslow East
940GZZLUHWT|Hounslow West
940GZZLUHPC|Hyde Park Corner
940GZZLUICK|Ickenham
910GILFORD|Ilford
940GZZDLISL|Island Gardens
910GIVER|Iver
940GZZLUKNG|Kennington
940GZZLUKSL|Kensal Green
940GZZLUKOY|Kensington (Olympia)
940GZZLUKSH|Kentish Town
940GZZLUKEN|Kenton
940GZZLUKWG|Kew Gardens
940GZZLUKBN|Kilburn
940GZZLUKPK|Kilburn Park
940GZZDLKGV|King George V
940GZZLUKSX|King's Cross St. Pancras
940GZZLUKBY|Kingsbury
940GZZLUKNB|Knightsbridge
940GZZLULAD|Ladbroke Grove
940GZZLULBN|Lambeth North
940GZZLULGT|Lancaster Gate
940GZZDLLDP|Langdon Park
910GLANGLEY|Langley (Berks)
940GZZLULRD|Latimer Road
940GZZLULSQ|Leicester Square
940GZZDLLEW|Lewisham
940GZZLULYN|Leyton
940GZZLULYS|Leytonstone
940GZZDLLIM|Limehouse
940GZZLULVT|Liverpool Street
910GLIVSTLL|Liverpool Street
940GZZLULNB|London Bridge
940GZZDLLCA|London City Airport
910GLIVST|London Liverpool Street
910GPADTON|London Paddington
940GZZLULGN|Loughton
940GZZLUMVL|Maida Vale
910GMDNHEAD|Maidenhead
940GZZLUMRH|Manor House
910GMANRPK|Manor Park
940GZZLUMSH|Mansion House
940GZZLUMBA|Marble Arch
910GMRYLAND|Maryland
940GZZLUMYB|Marylebone
940GZZLUMED|Mile End
940GZZLUMHL|Mill Hill East
940GZZLUMMT|Monument
940GZZLUMPK|Moor Park
940GZZLUMGT|Moorgate
940GZZLUMDN|Morden
940GZZLUMTC|Mornington Crescent
940GZZDLMUD|Mudchute
940GZZLUNDN|Neasden
940GZZLUNBP|Newbury Park
940GZZNEUGST|Nine Elms
940GZZLUNAN|North Acton
940GZZLUNEN|North Ealing
940GZZLUNGW|North Greenwich
940GZZLUNHA|North Harrow
940GZZLUNWY|North Wembley
940GZZLUNFD|Northfields
940GZZLUNHT|Northolt
940GZZLUNKP|Northwick Park
940GZZLUNOW|Northwood
940GZZLUNWH|Northwood Hills
940GZZLUNHG|Notting Hill Gate
940GZZLUOAK|Oakwood
940GZZLUODS|Old Street
940GZZLUOSY|Osterley
940GZZLUOVL|Oval
940GZZLUOXC|Oxford Circus
940GZZLUPAC|Paddington
910GPADTLL|Paddington
940GZZLUPAH|Paddington (H&C Line)-Underground
940GZZLUPKR|Park Royal
940GZZLUPSG|Parsons Green
940GZZLUPVL|Perivale
940GZZLUPCC|Piccadilly Circus
940GZZLUPCO|Pimlico
940GZZLUPNR|Pinner
940GZZLUPLW|Plaistow
940GZZDLPDK|Pontoon Dock
940GZZDLPOP|Poplar
940GZZLUPRD|Preston Road
940GZZDLPRE|Prince Regent
940GZZDLPUD|Pudding Mill Lane
940GZZLUPYB|Putney Bridge
940GZZLUQPS|Queen's Park
940GZZLUQBY|Queensbury
940GZZLUQWY|Queensway
940GZZLURVP|Ravenscourt Park
940GZZLURYL|Rayners Lane
910GRDNGSTN|Reading
940GZZLURBG|Redbridge
940GZZLURGP|Regent's Park
940GZZLURMD|Richmond
940GZZLURKW|Rickmansworth
940GZZLURVY|Roding Valley
910GROMFORD|Romford
940GZZDLRAL|Royal Albert
940GZZLURYO|Royal Oak
940GZZDLRVC|Royal Victoria
940GZZLURSP|Ruislip
940GZZLURSG|Ruislip Gardens
940GZZLURSM|Ruislip Manor
940GZZLURSQ|Russell Square
910GSVNKNGS|Seven Kings
940GZZLUSVS|Seven Sisters
940GZZDLSHA|Shadwell
910GSHENFLD|Shenfield
940GZZLUSBC|Shepherd's Bush (Central)
940GZZLUSBM|Shepherd's Bush Market
940GZZLUSSQ|Sloane Square
910GSLOUGH|Slough
940GZZLUSNB|Snaresbrook
940GZZLUSEA|South Ealing
940GZZLUSHH|South Harrow
940GZZLUSKS|South Kensington
940GZZLUSKT|South Kenton
940GZZDLSOQ|South Quay
940GZZLUSRP|South Ruislip
940GZZLUSWN|South Wimbledon
940GZZLUSWF|South Woodford
910GSTHALL|Southall
940GZZLUSFS|Southfields
940GZZLUSGT|Southgate
940GZZLUSWK|Southwark
940GZZLUSJP|St. James's Park
940GZZLUSJW|St. John's Wood
940GZZLUSPU|St. Paul's
940GZZLUSFB|Stamford Brook
940GZZLUSTM|Stanmore
940GZZDLSTL|Star Lane
940GZZLUSGN|Stepney Green
940GZZLUSKW|Stockwell
940GZZLUSGP|Stonebridge Park
940GZZLUSTD|Stratford
940GZZDLSTD|Stratford
910GSTFD|Stratford (London)
940GZZDLSHS|Stratford High Street
940GZZDLSIT|Stratford International
940GZZLUSUH|Sudbury Hill
940GZZLUSUT|Sudbury Town
940GZZLUSWC|Swiss Cottage
910GTAPLOW|Taplow
940GZZLUTMP|Temple
940GZZLUTHB|Theydon Bois
940GZZLUTBC|Tooting Bec
940GZZLUTBY|Tooting Broadway
940GZZLUTCR|Tottenham Court Road
910GTOTCTRD|Tottenham Court Road
940GZZLUTMH|Tottenham Hale
940GZZLUTAW|Totteridge & Whetstone
940GZZDLTWG|Tower Gateway
940GZZLUTWH|Tower Hill
940GZZLUTFP|Tufnell Park
940GZZLUTNG|Turnham Green
940GZZLUTPN|Turnpike Lane
910GTWYFORD|Twyford
940GZZLUUPM|Upminster
940GZZLUUPB|Upminster Bridge
940GZZLUUPY|Upney
940GZZLUUPK|Upton Park
940GZZLUUXB|Uxbridge
940GZZLUVXL|Vauxhall
940GZZLUVIC|Victoria
940GZZLUWWL|Walthamstow Central
940GZZLUWSD|Wanstead
940GZZLUWRR|Warren Street
940GZZLUWKA|Warwick Avenue
940GZZLUWLO|Waterloo
940GZZLUWAF|Watford
940GZZLUWYC|Wembley Central
940GZZLUWYP|Wembley Park
940GZZLUWTA|West Acton
940GZZLUWBN|West Brompton
910GWDRYTON|West Drayton
910GWEALING|West Ealing
940GZZLUWFN|West Finchley
940GZZLUWHM|West Ham
940GZZDLWHM|West Ham
940GZZLUWHP|West Hampstead
940GZZLUWHW|West Harrow
940GZZDLWIQ|West India Quay
940GZZLUWKN|West Kensington
940GZZLUWRP|West Ruislip
940GZZDLWSV|West Silvertown
940GZZLUWSP|Westbourne Park
940GZZDLWFE|Westferry
940GZZLUWSM|Westminster
940GZZLUWCY|White City
940GZZLUWPL|Whitechapel
910GWCHAPXR|Whitechapel
940GZZLUWIG|Willesden Green
940GZZLUWJN|Willesden Junction
940GZZLUWIM|Wimbledon
940GZZLUWIP|Wimbledon Park
940GZZLUWOG|Wood Green
940GZZLUWLA|Wood Lane
940GZZLUWOF|Woodford
940GZZLUWOP|Woodside Park
910GWOLWXR|Woolwich
940GZZDLWLA|Woolwich Arsenal"""
        names.lines().mapNotNull { row ->
            val parts=row.split("|",limit=2)
            val pos=StationDistances.position(parts[0]) ?: return@mapNotNull null
            Triple(parts[1],pos.first,pos.second)
        }
    }
    fun describe(point:Checkpoint):String {
        val pos=StationDistances.position(point.station,point.stationLabel) ?: return "Area unknown"
        val borough=LondonAreas.borough(pos)
        val nearest=landmarks.minByOrNull { (_,lat,lon) ->
            val dy=lat-pos.first
            val dx=(lon-pos.second)*cos(pos.first*PI/180)
            dy*dy+dx*dx
        }
        val near=nearest?.takeIf {
            val dy=(it.second-pos.first)*111
            val dx=(it.third-pos.second)*111*cos(pos.first*PI/180)
            hypot(dx,dy)<1.5
        }?.first
        return when {
            borough!=null && near!=null -> borough+" · near "+near
            borough!=null -> borough
            near!=null -> "Near "+near
            else -> "Outside mapped London area"
        }
    }
}
