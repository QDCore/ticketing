# ---------- 1단계: 빌드 ----------
# JDK와 Gradle이 필요한 것은 빌드할 때뿐이다.
FROM eclipse-temurin:21-jdk AS builder

WORKDIR /build

# 의존성 목록만 먼저 복사해 받아 둔다.
# 소스만 바뀌었을 때 이 레이어가 캐시에 남아 재빌드가 훨씬 빨라진다.
COPY gradlew .
COPY gradle gradle
COPY build.gradle settings.gradle ./
RUN chmod +x gradlew && ./gradlew dependencies --no-daemon

# 소스를 복사하고 빌드한다.
# 테스트는 MySQL과 Redis가 있어야 돌아가므로 이미지 빌드 단계에서는 제외한다.
# 테스트 실행은 CI(GitHub Actions)가 담당한다.
COPY src src
RUN ./gradlew bootJar --no-daemon -x test

# ---------- 2단계: 실행 ----------
# 실행에는 JRE만 있으면 된다. JDK와 Gradle 캐시가 빠져 이미지가 훨씬 작아진다.
FROM eclipse-temurin:21-jre

WORKDIR /app

# root로 실행하면 컨테이너가 뚫렸을 때 피해가 커진다. 전용 계정을 만들어 권한을 낮춘다.
RUN groupadd --system ticketing && useradd --system --gid ticketing ticketing

COPY --from=builder /build/build/libs/*.jar app.jar
RUN chown ticketing:ticketing app.jar

USER ticketing

EXPOSE 8080

# 컨테이너는 메모리 한도가 따로 있으므로 JVM이 호스트 전체 메모리를 기준으로 삼지 않도록
# 컨테이너에 할당된 양의 비율로 힙을 잡게 한다.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0"

ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar app.jar"]
