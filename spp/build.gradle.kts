plugins {
    id("java-library")
}

// 안경 앱(:app)과 폰 브릿지(:phone)가 함께 쓰는 SPP 프로토콜. 안드로이드에 의존하지 않아
// 순수 JVM 테스트로 패킷·파싱·라우팅을 전수 확인한다.
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
