
<!--
version	"2.0"	指定使用 XSLT 2.0 规范（支持 XPath 2.0 序列、not(@id = (...)) 等集合/序列表达式）。
:xsl	"[http://www.w3.org/1999/XSL/Transform](http://www.w3.org/1999/XSL/Transform)"	XSLT 转换指令的标准命名空间前缀 xsl。
xmlns:xs	"[http://www.w3.org/2001/XMLSchema](http://www.w3.org/2001/XMLSchema)"	XML Schema 命名空间前缀 xs（声明备用，当前模板中未直接调用 xs:* 函数）。
xmlns:fixr	"[http://fixprotocol.io/2020/orchestra/repository](http://fixprotocol.io/2020/orchestra/repository)"	FIX Orchestra 仓库 XML 的目标命名空间，所有匹配 FIX Orchestra 元素的 XPath 都使用 fixr: 前缀。
-->
<xsl:stylesheet version="2.0"
    xmlns:xsl="http://www.w3.org/1999/XSL/Transform"
    xmlns:xs="http://www.w3.org/2001/XMLSchema"
    xmlns:functx="http://www.functx.com"
    xmlns:fixr="http://fixprotocol.io/2020/orchestra/repository"
    xmlns:dc="http://purl.org/dc/elements/1.1/">
		<!-- 指定转换输出格式为标准 XML。-->
    <xsl:output method="xml" />
		<!-- 移除所有元素节点中仅包含空白字符的文本节点，避免多余缩进/空行干扰输出排版。-->
    <xsl:strip-space elements="*" />
		<!-- 保留 XML 声明（<?xml version="1.0" encoding="UTF-8"?>）并对输出 XML 进行缩进格式化。-->
    <xsl:output omit-xml-declaration="no" indent="yes" />
		<!-- 默认复制规则。对任意属性（@*）或节点（node()）执行 <xsl:copy>，并通过 <xsl:apply-templates select="@* | node()"/> 递归处理其子节点与属性。未被更具体模板拦截的内容都会走此模板保留下来。-->
    <xsl:template match="@* | node()">
        <xsl:copy>
            <xsl:apply-templates select="@* | node()" />
        </xsl:copy>
    </xsl:template>

    <!-- filter out fields that are not used in QFJ tests -->
    <!-- Field 1492 ComplexEventStartDate is included to prove successful compilation of a field extending UTCDateOnly -->
		<!-- 过滤掉 fixr:fields 下 @id 不在指定白名单集合（共 107 个 ID，含 '6'、'8'、'11'、'21'、'35'、'38'、'40'、'54'、'55'、'1492'、'321007' 等）的所有 fixr:field 元素。-->
    <xsl:template
        match="fixr:fields/fixr:field[not(@id = (
                                          '6', '8', '9', '10', '11', '19', '21', '22', '33',
                                          '34', '35', '38', '40', '43', '44', '45', '48', '49',
                                          '50', '52', '54', '55', '56', '57', '58', '59', '60',
                                          '89', '90', '91', '93', '95', '96', '97', '110', '115',
                                          '116', '122', '128', '129', '131', '134', '135', '142',
                                          '143', '144', '145', '146', '149', '152', '155', '167',
                                          '193', '212', '213', '268', '269', '270', '271', '277',
                                          '278', '279', '320', '322', '323', '336', '347', '369',
                                          '372', '380', '393', '447', '448', '452', '453', '460',
                                          '548', '549', '550', '552', '553', '554', '555', '560',
                                          '600', '627', '628', '629', '630', '918', '923', '924',
                                          '925', '1128', '1129', '1262', '1268', '1269', '1270',
                                          '1271', '1272', '1156', '1400', '1401', '1402', '1403',
                                          '1404', '1483', '1484', '1491', '1492', '1779', '321007'))]"/>

    <!-- filter out components that are not used in QFJ tests -->
		<!-- 过滤掉 fixr:components 下除组件 1002（FinancingDetails）、1003（Instrument）、1005（InstrumentLeg）、1024（StandardHeader）、1025（StandardTrailer）之外的所有 fixr:component。-->
    <xsl:template
        match="fixr:components/fixr:component[not(@id = '1002' or
                                        		  @id = '1003' or
                                        		  @id = '1005' or
                                        		  @id = '1024' or
                                        		  @id = '1025')]"/>

    <!-- filter out group that are not used in QFJ tests -->
		<!-- 过滤掉 fixr:groups 下除组 1012（Parties）、2029（LinesOfTextGrp）、2031（MDFullGrp）、2045（QuotReqGrp）、2046（QuotReqLegsGrp）、2059（SideCrossOrdModGrp）、2085（HopGrp）、2145（ComplexEvents）、2146（ComplexEventDates）之外的所有 fixr:group。-->
    <xsl:template
        match="fixr:groups/fixr:group[not(@id = '1012' or
        								  @id = '2029' or
        								  @id = '2031' or
        								  @id = '2045' or
        								  @id = '2046' or
        								  @id = '2059' or
                                          @id = '2085' or
                                          @id = '2145' or
                                          @id = '2146' )]"/>

    <!-- filter out messages that are not used in QFJ tests -->
		<!-- 过滤掉 fixr:messages 下除指定 13 种消息类型（'7'、 'B'、'C'、'D'、'R'、'W'、'X'、'b'、'd'、's'、'AA'、'BE'、'j'）之外的所有 fixr:message。-->
    <xsl:template
        match="fixr:messages/fixr:message[not(@msgType = '7' or
        									  @msgType = 'B' or
        									  @msgType = 'C' or
        									  @msgType = 'D' or
        									  @msgType = 'R' or
        									  @msgType = 'W' or
        									  @msgType = 'X' or
        									  @msgType = 'b' or
        									  @msgType = 'd' or
        									  @msgType = 's' or
        									  @msgType = 'AA' or
        									  @msgType = 'BE' or
        									  @msgType = 'j')]"/>

 	<!-- ******************************** -->
 	<!-- COMPONENTS -->
 	<!-- ******************************** -->

 	<!-- FinancingDetails -->
	<!-- 在组件 1002（FinancingDetails）中，仅保留 @id='918' 的 fieldRef，移除其余 fieldRef。-->
 	<xsl:template
        match="fixr:components/fixr:component[(@id='1002')]/fixr:fieldRef[not(@id='918')]" />
		<!-- 移除组件 1002（FinancingDetails）下的所有 groupRef。-->
   	<xsl:template
        match="fixr:components/fixr:component[(@id='1002')]/fixr:groupRef" />
		<!-- 移除组件 1002（FinancingDetails）下的所有 groupRef。 -->
   	<xsl:template
        match="fixr:components/fixr:component[(@id='1002')]/fixr:componentRef" />        

 	<!-- Instrument -->
	<!-- 在组件 1003（Instrument）中，仅保留 @id 为 '22'、'55'、'167' 或 '460' 的 fieldRef。-->
 	<xsl:template
        match="fixr:components/fixr:component[(@id='1003')]/fixr:fieldRef[not(@id='22' or
                                                                              @id='55' or
                                                                              @id='167' or
                                                                              @id='460')]" />
<!--   	<xsl:template -->
<!--         match="fixr:components/fixr:component[(@id='1003')]/fixr:fieldRef[not(@id='55')]" /> -->
   	<xsl:template
        match="fixr:components/fixr:component[(@id='1003')]/fixr:componentRef" />
   	<xsl:template
        match="fixr:components/fixr:component[(@id='1003')]/fixr:groupRef[not(@id='2145')]" />

 	<!-- InstrumentLeg -->
	<!-- 在组件 1005（InstrumentLeg）中，仅保留 @id='600' 的 fieldRef。-->
 	<xsl:template
        match="fixr:components/fixr:component[(@id='1005')]/fixr:fieldRef[not(@id='600')]" />
   	<xsl:template
        match="fixr:components/fixr:component[(@id='1005')]/fixr:componentRef" />
   	<xsl:template
        match="fixr:components/fixr:component[(@id='1005')]/fixr:groupRef" />

 	<!-- StandardHeader (@id='1024') -->
    <!-- include everything -->

 	<!-- StandardTrailer (@id='1025') -->
 	<!-- include everything -->

 	<!-- ******************************** -->
 	<!-- GROUPS -->
 	<!-- ******************************** -->

 	<!-- Parties ______________ -->
		<!-- 移除组 1012（Parties）下的所有 groupRef。-->
    <xsl:template
       	match="fixr:groups/fixr:group[(@id='1012')]/fixr:groupRef" />
	<!-- 移除组 1012（Parties）下的所有 componentRef。-->
	<xsl:template
        match="fixr:groups/fixr:group[(@id='1012')]/fixr:componentRef" />
    <xsl:template
       	match="fixr:groups/fixr:group[(@id='1012')]/fixr:fieldRef[not(@id='447' or
       																  @id='448' or
                                                                      @id='452')]" />

 	<!-- LinesOfTextGrp ______________ -->
 	<xsl:template
        match="fixr:groups/fixr:group[(@id='2029')]/fixr:fieldRef[not(@id='58')]" />
    <xsl:template
       	match="fixr:groups/fixr:group[(@id='2029')]/fixr:groupRef" />
	<xsl:template
        match="fixr:groups/fixr:group[(@id='2029')]/fixr:componentRef" />

    <!-- There are no nested groups or components -->

 	<!-- MDFullGrp ______________ -->
   	<xsl:template
        match="fixr:groups/fixr:group[(@id='2031')]/fixr:groupRef" />
	<xsl:template
        match="fixr:groups/fixr:group[(@id='2031')]/fixr:componentRef" />
  	<xsl:template
        match="fixr:groups/fixr:group[(@id='2031')]/fixr:fieldRef[not(@id='269' or
         															  @id='270' or
         															  @id='278')]" />


 	<!-- QuotReqGrp ______________ -->
	<xsl:template
        match="fixr:groups/fixr:group[(@id='2045')]/fixr:fieldRef[not(@id='193')]" />
   	<xsl:template
        match="fixr:groups/fixr:group[(@id='2045')]/fixr:groupRef[not(@id='2046')]" />
 	<xsl:template
        match="fixr:groups/fixr:group[(@id='2045')]/fixr:componentRef[not(@id='1003' or
         																  @id='1002')]" />

 	<!-- QuotReqLegsGrp ______________ -->
 	<xsl:template
        match="fixr:groups/fixr:group[(@id='2046')]/fixr:componentRef[not(@id='1005')]" />
   	<xsl:template
        match="fixr:groups/fixr:group[(@id='2046')]/fixr:groupRef" />
	<xsl:template
        match="fixr:groups/fixr:group[(@id='2046')]/fixr:fieldRef" />

 	<!-- SideCrossOrdModGrp ______________ -->
 	<xsl:template
        match="fixr:groups/fixr:group[(@id='2059')]/fixr:componentRef" />
   	<xsl:template
        match="fixr:groups/fixr:group[(@id='2059')]/fixr:groupRef[not(@id='1012')]" />
	<xsl:template
	    match="fixr:groups/fixr:group[(@id='2059')]/fixr:fieldRef[not(@id='54' or
                                                                      @id='11')]" />

	<!-- Complex Events -->
	<xsl:template
			match="fixr:groups/fixr:group[(@id='2145')]/fixr:componentRef" />
	<xsl:template
			match="fixr:groups/fixr:group[(@id='2145')]/fixr:fieldRef[not(@id='1484')]" />
	<xsl:template
			match="fixr:groups/fixr:group[(@id='2145')]/fixr:groupRef[not(@id='2146')]" />

	<!-- Complex Event Dates -->
	<xsl:template
			match="fixr:groups/fixr:group[(@id='2146')]/fixr:componentRef" />
	<xsl:template
			match="fixr:groups/fixr:group[(@id='2146')]/fixr:groupRef" />
	<xsl:template
			match="fixr:groups/fixr:group[(@id='2146')]/fixr:fieldRef[not(@id='1492')]" />

	<!-- HopGrp 2085 ______________ -->
 	<!-- include everything -->

 	<!-- ******************************** -->
	<!-- MESSAGES -->
	<!-- ******************************** -->

 	<!-- ******* Advertisement -->
	<!-- Advertisement（35=7）结构中仅保留组件 1024、1025、1003 的引用。 -->
 	<xsl:template
        match="fixr:message[@msgType='7']/fixr:structure/fixr:componentRef[not(@id='1024' or
                                                                          @id='1025' or
                                                                          @id='1003')]" />
		<!-- 移除 Advertisement 结构中的全部 groupRef。-->
    <xsl:template
        match="fixr:message[@msgType='7']/fixr:structure/fixr:groupRef" />
    <xsl:template
        match="fixr:message[@msgType='7']/fixr:structure/fixr:fieldRef" />

 	<!-- ******* News -->
 	<xsl:template
        match="fixr:message[@msgType='B']/fixr:structure/fixr:componentRef[not(@id='1024' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='B']/fixr:structure/fixr:groupRef[not(@id='2029')]" />
    <xsl:template
        match="fixr:message[@msgType='B']/fixr:structure/fixr:fieldRef" />

	<!--  ******* Email -->
 	<xsl:template
        match="fixr:message[@msgType='C']/fixr:structure/fixr:componentRef[not(@id='1024' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='C']/fixr:structure/fixr:groupRef" />
    <xsl:template
        match="fixr:message[@msgType='C']/fixr:structure/fixr:fieldRef" />

	<!--  ******* New Single Order : This is very much a hack just  to ensure that HandlInst gets included in the code gen 
	      and overwrites legacy code gen, the orchestra code gen does not write fields that are not included in messages 
	      or their group/components -->
 	<xsl:template
        match="fixr:message[@msgType='D']/fixr:structure/fixr:componentRef[not(@id='1024' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='D']/fixr:structure/fixr:fieldRef[not(@id='21' or
                                                                       @id='40')]" />
    <xsl:template
        match="fixr:message[@msgType='D']/fixr:structure/fixr:groupRef[not(@id='1012')]" />

    <!-- ******* QuoteRequest -->
 	<xsl:template
        match="fixr:message[@msgType='R']/fixr:structure/fixr:componentRef[not(@id='1024' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='R']/fixr:structure/fixr:groupRef[not(@id='2045')]" />
	<xsl:template
        match="fixr:message[@msgType='R']/fixr:structure/fixr:fieldRef[not(@id='131')]" />

 	<!-- ******* MarketDataSnapshotFullRefresh -->
 	<xsl:template
        match="fixr:message[@msgType='W']/fixr:structure/fixr:componentRef[not(@id='1003' or
        																   @id='1024' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='W']/fixr:structure/fixr:groupRef[not(@id='2031')]" />
    <xsl:template
        match="fixr:message[@msgType='W']/fixr:structure/fixr:fieldRef" />

 	<!-- ******* MarketDataIncrementalRefresh -->
 	<xsl:template
        match="fixr:message[@msgType='X']/fixr:structure/fixr:componentRef[not(@id='1003' or
                                                                           @id='1024' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='X']/fixr:structure/fixr:groupRef" />
    <xsl:template
        match="fixr:message[@msgType='X']/fixr:structure/fixr:fieldRef" />

 	<!-- ******* MassQuoteAck -->
 	<xsl:template
        match="fixr:message[@msgType='b']/fixr:structure/fixr:componentRef[not(@id='1024' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='b']/fixr:structure/fixr:groupRef" />
    <xsl:template
        match="fixr:message[@msgType='b']/fixr:structure/fixr:fieldRef" />

	<!-- ******* SecurityDefinition -->
	<xsl:template
			match="fixr:message[@msgType='d']/fixr:structure/fixr:componentRef[not(@id='1024' or
                                                                               @id='1025' or
                                                                               @id='1003')]" />
	<xsl:template
			match="fixr:message[@msgType='d']/fixr:structure/fixr:groupRef" />
	<xsl:template
			match="fixr:message[@msgType='d']/fixr:structure/fixr:fieldRef[not(@id='58' or
			                                                               @id='320' or
																		   @id='322' or
																		   @id='323')]" />
	<!-- or
			                                                               @id='336' or
																		   @id='393')]" / -->

 	<!-- ******* Cross Order -->
 	<xsl:template
        match="fixr:message[@msgType='s']/fixr:structure/fixr:componentRef[not(@id='1003' or
        															       @id='1024' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='s']/fixr:structure/fixr:groupRef[not(@id='2059')]" />
    <xsl:template
        match="fixr:message[@msgType='s']/fixr:structure/fixr:fieldRef[not(@id='548' or
        															   @id='549' or
        															   @id='550')]" />

	<!-- ******* Derivative Security List -->
 	<xsl:template
        match="fixr:message[@msgType='AA']/fixr:structure/fixr:componentRef[not(@id='1003' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='AA']/fixr:structure/fixr:groupRef" />
    <xsl:template
        match="fixr:message[@msgType='AA']/fixr:structure/fixr:fieldRef[not(@id='560')]" />

 	<!-- ******* UserRequest -->
 	<xsl:template
        match="fixr:message[@msgType='BE']/fixr:structure/fixr:componentRef[not(@id='1024' or
                                                                           @id='1025')]" />
    <xsl:template
        match="fixr:message[@msgType='BE']/fixr:structure/fixr:groupRef" />
    <xsl:template
        match="fixr:message[@msgType='BE']/fixr:structure/fixr:fieldRef" />

	<!-- ******* Business Message Reject -->
	<xsl:template
			match="fixr:message[@msgType='j']/fixr:structure/fixr:componentRef[not(@id='1003' or
                                                                               @id='1025')]" />
	<xsl:template
			match="fixr:message[@msgType='j']/fixr:structure/fixr:groupRef" />
	<xsl:template
			match="fixr:message[@msgType='j']/fixr:structure/fixr:fieldRef[not(@id='45' or
																		   @id='58' or
																		   @id='372' or
                                                                           @id='380')]" />
</xsl:stylesheet>
