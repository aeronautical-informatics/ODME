package xml.schema;

/** ODME writes the model schema as ses.xsd. Pruning can also leave adjacent entity levels. */
public enum SesSchema {
    MODEL, SCENARIO;

    public String text() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\r\n"
                     + "<xs:schema xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" elementFormDefault=\"qualified\"\r\n"
                     + "    xmlns:vc=\"http://www.w3.org/2007/XMLSchema-versioning\" vc:minVersion=\"1.1\">\r\n"
                     + "    \r\n" + "        <xs:complexType name=\"aspectType\">\r\n"
                     + "        <xs:sequence>\r\n"
                     + "            <xs:element minOccurs=\"0\" maxOccurs=\"unbounded\" ref=\"entity\"/>\r\n"
                     + "        </xs:sequence>\r\n"
                     + "        <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "    </xs:complexType>\r\n" + "\r\n"
                     + "    <xs:complexType name=\"multiAspectType\">\r\n" + "        <xs:sequence>\r\n"
                     + "            <xs:element minOccurs=\"0\" maxOccurs=\"unbounded\" ref=\"entity\"/>\r\n"
                     + "        </xs:sequence>\r\n"
                     + "        <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "        <xs:attribute name=\"constraint\" use=\"optional\"/>\r\n"
                     + "    </xs:complexType>\r\n" + "\r\n"
                     + "    <xs:complexType name=\"specializationType\">\r\n" + "        <xs:sequence>\r\n"
                     + "            <xs:element minOccurs=\"0\" maxOccurs=\"unbounded\" ref=\"entity\"/>\r\n"
                     + "        </xs:sequence>\r\n"
                     + "        <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "    </xs:complexType>\r\n" + "\r\n" + "\r\n"
                     + "    <xs:complexType name=\"varType\"> \r\n" + "        <xs:sequence>\r\n"
                     + "            <xs:element minOccurs=\"0\" maxOccurs=\"unbounded\" ref=\"entity\"/>\r\n"
                     + "        </xs:sequence>\r\n"
                     + "        <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "        <xs:attribute name=\"type\" use=\"optional\"/>\r\n"
                     + "        <xs:attribute name=\"default\" use=\"optional\"/>\r\n"
                     + "        <xs:attribute name=\"lower\" use=\"optional\"/>\r\n"
                     + "        <xs:attribute name=\"upper\" use=\"optional\"/>\r\n" + "        \r\n"
                     + "    </xs:complexType>\r\n" + "\r\n" + "\r\n"
                     + """
            <xs:complexType name="operationalRef">
                <xs:attribute name="id" type="xs:string" use="required"/>
            </xs:complexType>
            <xs:attributeGroup name="operationalReview">
                <xs:attribute name="status" type="xs:string"/>
                <xs:attribute name="reviewedBy" type="xs:string"/>
                <xs:attribute name="reviewDate" type="xs:date"/>
            </xs:attributeGroup>
            <xs:complexType name="operationalScenarioType">
                <xs:sequence>
                    <xs:element name="name" type="xs:string"/>
                    <xs:element name="description" type="xs:string"/>
                    <xs:element name="purpose" type="xs:string" minOccurs="0"/>
                    <xs:element name="startConditions" minOccurs="0">
                        <xs:complexType>
                            <xs:sequence>
                                <xs:element name="condition" maxOccurs="unbounded">
                                    <xs:complexType>
                                        <xs:attribute name="name" type="xs:string"/>
                                        <xs:attribute name="value" type="xs:string"/>
                                        <xs:attribute name="parameter" type="xs:string"/>
                                        <xs:attribute name="basis" type="xs:string"/>
                                    </xs:complexType>
                                </xs:element>
                            </xs:sequence>
                        </xs:complexType>
                    </xs:element>
                    <xs:element name="startOutsideOdd" type="xs:string" minOccurs="0"/>
                    <xs:element name="events" minOccurs="0">
                        <xs:complexType>
                            <xs:sequence>
                                <xs:element name="event" maxOccurs="unbounded">
                                    <xs:complexType>
                                        <xs:sequence>
                                            <xs:element name="trigger" type="xs:string" minOccurs="0"/>
                                            <xs:element name="action" type="xs:string" minOccurs="0"/>
                                            <xs:element name="expectedOutput" type="xs:string" minOccurs="0"/>
                                        </xs:sequence>
                                        <xs:attribute name="number" type="xs:positiveInteger" use="required"/>
                                    </xs:complexType>
                                </xs:element>
                            </xs:sequence>
                        </xs:complexType>
                    </xs:element>
                    <xs:element name="behaviorTree" minOccurs="0">
                        <xs:complexType>
                            <xs:attribute name="name" type="xs:string" use="required"/>
                        </xs:complexType>
                    </xs:element>
                    <xs:element name="requirementRef" type="operationalRef" minOccurs="0" maxOccurs="unbounded"/>
                </xs:sequence>
                <xs:attribute name="id" type="xs:string" use="required"/>
                <xs:attribute name="category" type="xs:string"/>
                <xs:attribute name="risk" type="xs:string"/>
                <xs:attributeGroup ref="operationalReview"/>
            </xs:complexType>
            <xs:complexType name="requirementType">
                <xs:sequence>
                    <xs:element name="name" type="xs:string" minOccurs="0"/>
                    <xs:element name="text" type="xs:string"/>
                    <xs:element name="criterion" type="xs:string" minOccurs="0"/>
                    <xs:element name="rationale" type="xs:string" minOccurs="0"/>
                    <xs:element name="scenarioRef" type="operationalRef" minOccurs="0" maxOccurs="unbounded"/>
                </xs:sequence>
                <xs:attribute name="id" type="xs:string" use="required"/>
                <xs:attribute name="type" type="xs:string"/>
                <xs:attribute name="verification" type="xs:string"/>
                <xs:attributeGroup ref="operationalReview"/>
            </xs:complexType>
            <xs:complexType name="behaviourType">
                <xs:sequence>
                    <xs:element name="root" minOccurs="0">
                        <xs:complexType mixed="true">
                            <xs:sequence>
                                <xs:any processContents="skip" minOccurs="0" maxOccurs="unbounded"/>
                            </xs:sequence>
                            <xs:anyAttribute processContents="skip"/>
                        </xs:complexType>
                    </xs:element>
                </xs:sequence>
                <xs:attribute name="name" use="required"/>
            </xs:complexType>
            """
                     + "    <xs:element name=\"entity\">\r\n"
                     + "        <xs:complexType>\r\n" + "            <xs:sequence>\r\n"
                     + "                <xs:choice minOccurs=\"0\" maxOccurs=\"unbounded\">\r\n"
                     + (this == SCENARIO ? "                    <xs:element ref=\"entity\"/>\r\n" : "")
                     + "                    <xs:element ref=\"aspect\"/>\r\n"
                     + "                    <xs:element ref=\"specialization\"/>\r\n"
                     + "                    <xs:element ref=\"multiAspect\"/>\r\n"
                     + "                    <xs:element ref=\"var\"/>\r\n"
                     + "                    <xs:element ref=\"behaviour\"/>\r\n" + "                    \r\n"
                     + "                </xs:choice>            \r\n" + "                \r\n"
                     + "                <xs:element name=\"operationalScenario\" type=\"operationalScenarioType\" minOccurs=\"0\"/>\r\n"
                     + "                <xs:element name=\"requirement\" type=\"requirementType\" minOccurs=\"0\" maxOccurs=\"unbounded\"/>\r\n"
                     + "            </xs:sequence>\r\n" + "\r\n"
                     + "            <xs:attribute name=\"name\" use=\"required\"/>\r\n"
                     + "            <xs:attribute name=\"ref\" use=\"optional\"/>\r\n" + "          \r\n"
                     + "            <xs:assert test=\"every $x in .//entity satisfies empty($x//*[@name = $x/@name])\"/> \r\n"
                     + "            <xs:assert test=\"every $x in .//entity satisfies count(*[$x/@name = $x/following-sibling::*/@name]) = 0\"/>                \r\n"
                     + "            <xs:assert test=\"every $x in .//var satisfies count(*[@name = following-sibling::*/@name]) = 0\"/>                                     \r\n"
                     + "            \r\n" + "        </xs:complexType>      \r\n" + "        \r\n"
                     + "      \r\n" + "    </xs:element>\r\n" + "\r\n"
                     + "    <xs:element name=\"aspect\" type=\"aspectType\"/>\r\n"
                     + "    <xs:element name=\"multiAspect\" type=\"multiAspectType\"/>\r\n"
                     + "    <xs:element name=\"specialization\" type=\"specializationType\"/>\r\n"
                     + "    <xs:element name=\"var\" type=\"varType\"/>\r\n"
                     + "    <xs:element name=\"behaviour\" type=\"behaviourType\"/>   \r\n" + "\r\n" + "     \r\n"
                     + "</xs:schema>\r\n" + System.lineSeparator();
    }
}
