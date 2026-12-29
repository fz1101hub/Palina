package it.palinaroma.dati

// Scritto da strumenti/dati_fissi.py: non si cambia a mano.
// Confini di Roma Servizi per la Mobilità (CC BY 3.0 IT), del 2026-12-29.

/** Per zona, gli anelli dei confini nel formato "polyline" (5 decimali). */
internal val CONFINI_ZTL: Map<String, List<String>> = mapOf(
    "CENTRO_GIORNO" to listOf(
        "smv~FsmakAuAROwDiGuEUkLKQcA{JeAmF_BkFmAwCqAsBuAuAyFcCeGEkGrAsAE_GpD[m@e@eF_IhCy@qEg@uGi@aAs@yB_CmO?c@pC]vGaBhAi@~@kArGyLl@yCQmDmBgHaAcBf@CfEhFlBvAjEpBr@LZg@gBcKzCmAyDgJh@On@PpBmCbDwMjCsDf@aBpEqF^j@x@Vf@Iz@iAHo@E}@{@oB|@cGPWPDvBdEXHr@~AbCkExHfI~AiC~CvDxOfPpB`MjOkEBPR@?qAZeCxBiGpErBh@t@N~B?tDJ|AZnAjAvBv@f@dLvBrElAP|@kM`ZmCvEuAi@sEm@cIaFM@c@r@iBnEz@~@hAfCNFV`Ah@dIn@jFeBfBK|@oAjC[nBSjEb@~NW|Du@fCiBzCoIbMkLvN_DlDaKpG",
    ),
    "CENTRO_NOTTE" to listOf(
        "siu~FqtbkAqL~OwC~EwAxAiA`A}InFw@\\eBNCeEoGuEK}F_BgQgAkF_AaD}AcEuA}BcA{@oFoCmCUoB@kBRaEhAYUSBoHvDw@yGkIjCgA{HQ_CiBkHwAcJzNaDlKsUuFoS@M`@IZHtFhG`BdAnClAlAPmB}KrCy@JD`BjDr@fDbHoJdAv@xIzh@eBEWw@uB~@dBpHvb@iNR|A`Dw@`@vCpA[d@hCjBw@VHnB}DtGhGx@\\hCPrBi@n@hEgBtBuAnCcAxDa@~CGxFh@vHUfEi@xBw@bBeEnF",
        "_}u~Fw{ekAo@aBgJ{OnKgN_@iD_@SwKeLhAuBjBmAxTdVzFl_@BhD[t@wHnPsBt@s@mBLi@O_AtCaCEUwC`CSsBDQ_@sCReCKc@cBD",
    ),
    "TRIDENTE" to listOf(
        "mbw~FgndkAFS_@gBcEoPcAcKsKtK{HdCgAt@uL|U_A~A}CbDrCeCZH?j@qBjBYt@Av@h@fDb@p@t@Dh@o@RgBr@SZFL\\|@`KRRtHeFr@KbBJ`@QTo@\\_IHSpGV@{ATSDq@W}BLg@bNqE",
        "oiw~FiiekA^~DzEvRVPfA]FYaAcFFS~@O_EkVaDtDGj@",
    ),
    "TRASTEVERE_GIORNO" to listOf(
        "ort~FkuckA~A_HTk@XRJQIsArAv@R@z@gAwAoAlAi@`BWrCdAfBhAxAjBGNaAk@k@tAKGON_@z@D\\jDnBcBlFEf@tFbISp@sExB_CoBP_AOO{@m@Ut@{CcC?c@Nk@}ARi@SaCOGkAuA[z@kE",
        "mys~FwlbkAbEhDsAxDyFjMgFiERxDGJc@oFU_@mAYwAbLg@h@Qf@LhCE\\}A~AsBpA_BzCeClBaBh@o@hAoBp@oBRyBoAcEFcEc@Gh@Jd@rCn@I\\wCg@_@s@c@kC]YmBHgC}@s@HW`@eAOqA{GxQkNNe@pWc^zAmCv@sBz@d@RUl@uBTsBd@GbARBe@FApHb@dBhACxBP?BkBbHzF[dJ\\A",
    ),
    "TRASTEVERE_NOTTE" to listOf(
        "ort~FkuckA~A_HTk@XRJQIsArAv@R@z@gAwAoAlAi@|BS~EjC~FhHXL|GnJwBhDNbC_BpCsA_AZ}@{@{@e@nAwE~B_CoBP_AOO{@m@Ut@{CcC?c@Nk@}ARi@SaCOGkAuA[z@kE",
        "mys~FwlbkAbEhDsAxDyFjMgFiERxDGJc@oFU_@mAYwAbLg@h@Qf@LhCE\\}A~AsBpA_BzCeClBaBh@o@hAoBp@oBRyBoAcEFcEc@Gh@Jd@rCn@I\\wCg@_@s@c@kC]YmBHgC}@s@HW`@eAOqA{GxQkNNe@pWc^zAmCv@sBz@d@RUl@uBTsBd@GbARBe@FApHb@dBhACxBP?BkBbHzF[dJ\\A",
    ),
    "SAN_LORENZO" to listOf(
        "s|u~FcsjkAk@aAWIwPea@~MeMbOhMQlBpBW|GxFqBtE_RdSS]",
    ),
    "TESTACCIO" to listOf(
        "iar~FmvbkAeBV}DWkBm@wCuB}EoFiJsNZcCXy@dCgBZ@hAm@jPqKnErQo@j@fDjLiElCbDpL",
    ),
    "FASCIA_VERDE" to listOf(
        "wty~FcmyjAkCWyG|BuBHaS}C_LqGvBeDSaCkD}F{DsAcE`AuCpEwIu@gDoBoDFoKzEgBJaMcByF}E{@mFHwDjAkCfDkCnDmKOmBiDkDuBiGt@mAq@aBbLgP}@yA{BsNt@Y]kCwSjEiPsKyAqFuNyX?eA_BIj@_@GqAoAnAyMqJcP{Qw@sB`BiKXwHrA{Jz@kDdBs@S}Aq@I[~@}C`BeDzDoBeNbAoGkA{Oh@A\\_CYc@eAfAoAmFj@yMcJeEqDiF_Lyl@`DqDrCmHzFmDfGDb@pK|@JPuAoAqJtBWBuH}BdCSnDcJYkHp@aKc@mJuHFg@aMeCyJ{GcKkDeAmAga@yJu^}FVsI|@B@mFy@CKoGaAtAEzKwA?AxCbBXyAfCqN}AgMjAmP_@yK{AeD_KiUca@|AoOZ_LnDUvCnB?hHpFKjPgOdByErMTvU~GhE`ChEhEbBp@jDDP`AxDO@_@z`@yIfEOfDxB`Bw@xJYhdAz@tiAyKrGiCHiAi@iAsAMqIrByAi@iKmVaHkEiAkBk@aBoA_Of@gu@bA{_@nAgKbFuNtAaH_@w|@r@AXcCKo@aABKaGwCcShd@p@ha@_Q~BkGKoG`BiG\\NZwA_@QbAmEvSqPp@iBl@iG}BiRfKmLzIuB|@jEDdJtA~DrElGaBhDrApDdBTjCyAlD~BvBNhCeAt@mAp@gOnq@k[j\\aGrD?t@cAnJ{AfAEt@l@pYsDzMXpCa@|XfBxJfBnXpA@z@~@D@{@ta@vApGdB`EdCQn@^VTm@lIdFUv@l@\\Tw@zLxGzRfDpRrAlJoAd\\_MzXuDjDHrFvA`HjFRy@]q@f@aAhD}Ft@~@xAeCq@aAvLyQdCf@daAApBrAvIbYxCdFxNhBtAzBxZpXJfAi@tAfAT`IzIpByD^^fKwOLoAnUaTjX{MdHkFhBX`cA||BzCpL~BtNtJtr@tBrUe@Z_O{G_DQ_HrAo@yBeC`BsB`DXt@oM`I{KlS}BEuChFUe@iC~B`@dA{EfImGxDmGzLcDnDsWxCg_@pVwNc@y@mBCmEy@c@}AhACpF~Bf@^`AaAnL_@rs@lBxXCpEhChVc@tGaCvHn@nZb@dFp@t@r@k@d@h@nA~KSvBoCrG[pGiE~HRbLsBxGuGuFgOcBF}@gAO_@bAkH]yUt@qGUx@}GSkAu@]gA~@IhGe@r@aXr@cPtI`KtOhGbEvAhE~DxC?fBeJ|g@IrD`@|CrDzFzPdLrEbH?nB}K~WoB`CaD[uAvA^pAvFtCvKjK`AfC_@bEgIfVyErDaJn@m\\`ImFrCgL~CsHwBoBz@gBfFwHzAkHmAmJoKsCuAy`@wDaJE?}@k@JGt@eRnCEaAo@AAjA_Ma@sUz@kMlFaCfDgD[mQxCke@eALyKgE?cCtAu@zAhG|GwD~HkCvB_NvDkE{GsCxC|AhAhDvFl@a@fAbDLxDmGh]qD`BClAmFzBq@]Ez@cb@fQYsAkFdBY_@yBl@cU^wV~ImFR_GvCuEuC",
    ),
)
