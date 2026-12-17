package com.balni.r08ring;

import org.junit.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.File;

import javax.xml.parsers.DocumentBuilderFactory;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 1.8 의 핵심 수정이 <b>매니페스트에 실제로 들어갔는지</b> 파일을 그대로 읽어 확인한다.
 *
 * <p>앱을 나가면 접근성이 꺼지던 원인은 접근성 서비스가 {@code exported="false"} 였고,
 * 감시 서비스가 태스크와 함께 정리된({@code stopWithTask} 기본값 true) 것이었다.</p>
 */
public class ManifestTest {

    private static final String ANDROID = "http://schemas.android.com/apk/res/android";

    private Document manifest() throws Exception {
        File file = new File("src/main/AndroidManifest.xml");
        if (!file.isFile()) {
            file = new File("app/src/main/AndroidManifest.xml");
        }
        assertTrue("AndroidManifest.xml 을 찾지 못함: " + file.getAbsolutePath(), file.isFile());
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        return factory.newDocumentBuilder().parse(file);
    }

    private static Element component(Document document, String tag, String name) {
        NodeList nodes = document.getElementsByTagName(tag);
        for (int i = 0; i < nodes.getLength(); i++) {
            Element element = (Element) nodes.item(i);
            if (name.equals(element.getAttributeNS(ANDROID, "name"))) {
                return element;
            }
        }
        throw new AssertionError(tag + " 를 찾지 못함: " + name);
    }

    @Test
    public void accessibilityServiceCanBeReboundAfterTheAppIsLeft() throws Exception {
        Element service = component(manifest(), "service", ".service.RingA11yService");
        assertEquals("시스템이 다시 붙을 수 있어야 한다", "true", service.getAttributeNS(ANDROID, "exported"));
        assertEquals("태스크가 닫혀도 서비스가 죽으면 안 된다",
                "false", service.getAttributeNS(ANDROID, "stopWithTask"));
        assertEquals("외부 앱은 이 권한 없이는 붙지 못한다",
                "android.permission.BIND_ACCESSIBILITY_SERVICE",
                service.getAttributeNS(ANDROID, "permission"));
    }

    @Test
    public void accessibilityServiceStillDeclaresItselfToTheSystem() throws Exception {
        Element service = component(manifest(), "service", ".service.RingA11yService");
        NodeList actions = service.getElementsByTagName("action");
        boolean declared = false;
        for (int i = 0; i < actions.getLength(); i++) {
            Element action = (Element) actions.item(i);
            if ("android.accessibilityservice.AccessibilityService".equals(action.getAttributeNS(ANDROID, "name"))) {
                declared = true;
            }
        }
        assertTrue("접근성 서비스 인텐트 필터가 있어야 설정 목록에 뜬다", declared);
        assertTrue("설정 파일(메타데이터)이 연결돼 있어야 한다",
                service.getElementsByTagName("meta-data").getLength() >= 1);
    }

    @Test
    public void keepAliveServiceSurvivesTaskRemoval() throws Exception {
        Element service = component(manifest(), "service", ".service.RingKeepAliveService");
        assertEquals("false", service.getAttributeNS(ANDROID, "stopWithTask"));
        assertEquals("connectedDevice", service.getAttributeNS(ANDROID, "foregroundServiceType"));
        assertEquals("외부에서 시작할 수 없어야 한다", "false", service.getAttributeNS(ANDROID, "exported"));
    }

    @Test
    public void bootReceiverStillRestartsTheWatch() throws Exception {
        Element receiver = component(manifest(), "receiver", ".service.BootReceiver");
        NodeList actions = receiver.getElementsByTagName("action");
        boolean boot = false;
        boolean replaced = false;
        for (int i = 0; i < actions.getLength(); i++) {
            String name = ((Element) actions.item(i)).getAttributeNS(ANDROID, "name");
            boot |= "android.intent.action.BOOT_COMPLETED".equals(name);
            replaced |= "android.intent.action.MY_PACKAGE_REPLACED".equals(name);
        }
        assertTrue("재부팅 뒤 다시 살아나야 한다", boot);
        assertTrue("업데이트 뒤에도 다시 살아나야 한다", replaced);
    }

    @Test
    public void permissionsNeededForTheFixAreDeclared() throws Exception {
        Document document = manifest();
        String[] needed = {
                "android.permission.FOREGROUND_SERVICE",
                "android.permission.FOREGROUND_SERVICE_CONNECTED_DEVICE",
                "android.permission.RECEIVE_BOOT_COMPLETED",
                "android.permission.SCHEDULE_EXACT_ALARM",
        };
        NodeList permissions = document.getElementsByTagName("uses-permission");
        for (String permission : needed) {
            boolean found = false;
            for (int i = 0; i < permissions.getLength(); i++) {
                found |= permission.equals(((Element) permissions.item(i)).getAttributeNS(ANDROID, "name"));
            }
            assertTrue("권한 선언이 빠짐: " + permission, found);
        }
    }

    @Test
    public void launcherActivityIsExported() throws Exception {
        Element activity = component(manifest(), "activity", ".ui.MainActivity");
        assertEquals("true", activity.getAttributeNS(ANDROID, "exported"));
        assertNotNull(activity.getElementsByTagName("intent-filter"));
    }

    @Test
    public void writeSecureSettingsIsDeclaredSoShellCanGrantIt() throws Exception {
        NodeList permissions = manifest().getElementsByTagName("uses-permission");
        boolean found = false;
        for (int i = 0; i < permissions.getLength(); i++) {
            found |= "android.permission.WRITE_SECURE_SETTINGS"
                    .equals(((Element) permissions.item(i)).getAttributeNS(ANDROID, "name"));
        }
        assertTrue("pm grant 가 통하려면 매니페스트에 선언돼 있어야 한다", found);
    }

    @Test
    public void wakeActivityIsInvisibleAndOnlyShellCanOpenIt() throws Exception {
        Element activity = component(manifest(), "activity", ".service.WakeActivity");
        assertEquals("셀 상 워치독이 열 수 있어야 한다", "true", activity.getAttributeNS(ANDROID, "exported"));
        assertEquals("다른 앱은 열지 못하게 DUMP 권한으로 막는다",
                "android.permission.DUMP", activity.getAttributeNS(ANDROID, "permission"));
        assertEquals("화면을 차지하지 않는다",
                "@android:style/Theme.NoDisplay", activity.getAttributeNS(ANDROID, "theme"));
        assertEquals("true", activity.getAttributeNS(ANDROID, "noHistory"));
        assertEquals("true", activity.getAttributeNS(ANDROID, "excludeFromRecents"));
    }
}
