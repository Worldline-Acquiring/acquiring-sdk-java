# Worldline Acquiring Java SDK

## Introduction

The Java SDK helps you to communicate with the Worldline Acquiring API. Its primary features are:

* convenient Java wrapper around the API calls and responses
    * marshalls Java request objects to HTTP requests
    * unmarshalls HTTP responses to Java response objects or Java exceptions
* handling of all the details concerning authentication
* handling of required metadata

See the [Worldline Acquiring Documentation](https://docs.acquiring.worldline-solutions.com/Developer-Tools/sdk/java) for more information on how to use the SDK.

## Structure of this repository

This repository consists out of four main components:

1. The source code of the SDK itself: `/src/main/java/` and `/src/main/generated/` 
2. The source code of the SDK unit tests: `/src/test/java/`
3. The source code of the integration tests: `/src/it/java/`

## Requirements

The SDK requires Java 17 or later.

## Installation

Assuming you have [Maven](http://maven.apache.org/) installed, simply include the SDK as a Maven dependency:

    <dependency>
      <groupId>com.worldline-solutions.acquiring</groupId>
      <artifactId>acquiring-sdk-java</artifactId>
      <version>x.y.z</version>
    </dependency>

Alternatively, download the latest version of the SDK from GitHub. Choose the `acquiring-sdk-java-x.y.z-bin.zip` file from the [releases](https://github.com/Worldline-Acquiring/acquiring-sdk-java/releases) page, where `x.y.z` is the version number. Add all JAR files inside the `lib` folder of this file to your project, except for `acquiring-sdk-java-x.y.z-javadoc.jar` and `acquiring-sdk-java-x.y.z-sources.jar`.

## Building the repository

This repository uses [Maven](http://maven.apache.org/) to build. To build the SDK, execute the following command from its root directory (which contains the `pom.xml` file):

    mvn -clean package

The build will generate the following files in the `target` directory, where `x.y.z` is the version number:
* `acquiring-sdk-java-x.y.z.jar`, containing the compiled class files
* `acquiring-sdk-java-x.y.z-javadoc.jar`, containing the generated Javadoc
* `acquiring-sdk-java-x.y.z-sources.jar`, containing the source code
* `acquiring-sdk-java-x.y.z-src.zip`, containing the contents of this folder
* `acquiring-sdk-java-x.y.z-bin.zip`, containing the necessary JAR files for standalone deployments

To use it add all JAR files inside the `lib` folder of the `acquiring-sdk-java-x.y.z-bin.zip` file to your project, except for `acquiring-sdk-java-x.y.z-javadoc.jar` and `acquiring-sdk-java-x.y.z-sources.jar`.

## Dependencies

The SDK sends its requests with [Apache HttpClient](https://hc.apache.org/) 5. If you use Maven, the dependencies of the SDK are included automatically.
If you use the `-bin.zip` file, its `lib` folder contains all the libraries that the SDK needs, next to the JAR files of the SDK itself: `gson`, `error_prone_annotations` (a dependency of `gson`), `httpclient5`, `httpcore5`, `httpcore5-h2` and `slf4j-api`.

No class of the SDK has a type of Apache HttpClient in its public API.
If a call fails because of a problem with the communication, the `CommunicationException` has the exception of the library as its cause, for example `org.apache.hc.client5.http.HttpHostConnectException`.

To use your own TLS settings with a `DefaultConnectionBuilder`, use `withSslContext` and `withHostnameVerifier`.
The request for the OAuth2 access token does not use that connection, so give the same settings to the `OAuth2Authenticator`, with `new OAuth2Authenticator(configuration, sslContext, hostnameVerifier)`, and pass it to the `CommunicatorBuilder` with `withAuthenticator`.

Apache HttpClient 5 logs through [SLF4J](https://www.slf4j.org/).
If your project has no SLF4J binding, the first use prints `SLF4J: Failed to load class "org.slf4j.impl.StaticLoggerBinder"` and the messages of the library are discarded.
Add an SLF4J binding to your project to see them.
The logging of the SDK itself, through a `CommunicatorLogger`, does not use SLF4J and does not change.

## Asynchronous calls

Next to `Client`, the SDK has an `AsyncClient` that does not block a thread while it waits for the platform.
It has the same structure and the same method names as `Client`, but every method returns a `CompletableFuture`.
Create it with `Factory.createAsyncClient`, from the same `CommunicatorConfiguration` as a `Client`:

    try (AsyncClient client = Factory.createAsyncClient(configuration)) {
        CompletableFuture<Void> future = client.v1().ping().ping();
        future.get(10, TimeUnit.SECONDS);
    }

The operation that downloads a binary body takes a `BodyHandler`, as it does in `Client`, and returns a `CompletableFuture<Void>` that completes when the handler has finished.
The response is received completely before the handler is called.
The `Client` has not changed.

### Errors

What goes wrong with the call itself, such as an error response, a connection problem or a failed authentication, is reported by the future and does not make the method throw.
Invalid arguments, such as a `null` path parameter, make the method throw an exception, like the synchronous method does.
These are the same exceptions as the `Client` throws, for example the subclasses of `ApiException` and `CommunicationException`.
`get` throws an `ExecutionException` and `join` throws a `CompletionException`, with the exception of the SDK as their cause.
In a stage that depends on the future, for example `exceptionally`, the exception can be wrapped in a `CompletionException` as well:

    future.exceptionally(e -> {
        Throwable cause = e instanceof CompletionException ? e.getCause() : e;
        // handle the ApiException or CommunicationException
        return null;
    });

### Threads

The network I/O is done by daemon threads of the HTTP client.
The code that depends on a returned future, including a `BodyHandler`, does not run on those threads, but on a small pool of daemon threads that the connection creates and stops when it is closed.
If the authentication of a call fails, the future of the call is completed on the same threads, not on the thread that did the authentication.
To use your own executor, create the connection with `AsyncDefaultConnectionBuilder.withCompletionExecutor`.
The connection does not stop an executor that it was given.
To use your own TLS settings, use `AsyncDefaultConnectionBuilder.withSslContext` and `withHostnameVerifier`, and give the same settings to the `AsyncOAuth2Authenticator`, with `new AsyncOAuth2Authenticator(configuration, sslContext, hostnameVerifier)`, as the request for the OAuth2 access token does not use that connection.

Do not wait for another call of the SDK in code that depends on a returned future, for instance with `join()` inside `thenApply`.
The pool of the connection has 4 threads, and when all of them wait for a response, the responses cannot be handled: the calls wait for each other for ever.
Use `thenCompose` to continue with another call, or give the connection an executor with enough threads.
If the executor that was given to the connection refuses a task, for instance because it was stopped, the future of that call is completed on a thread of the HTTP client, and the code that depends on it runs there.
Do not stop that executor while calls are running.

### Cancelling and closing

Completing a returned future before the call has ended cancels the call: the connection that it uses is released.
This is what happens when you cancel the future with `cancel(true)`, and also when it is completed in another way, for example `future.orTimeout(10, TimeUnit.SECONDS)`.
A request for an OAuth2 access token that other calls are waiting for is not cancelled, so cancelling one call does not affect the others.
Closing the `AsyncClient` is safe to repeat. It fails the calls that are still running with a `CommunicationException`, and a call after it fails with an `IllegalStateException`.

### Limits

The `AsyncClient` keeps a response in memory: by default a response body can be at most 10 MB.
A call that exceeds this limit fails. To change the limit, create the connection with `AsyncDefaultConnectionBuilder.withMaxBodySize`.
The files of a multipart request are not kept in memory: they are read, on a thread of the connection, and sent while they are read, so their size is not limited.
If reading a file fails, the call fails with a `CommunicationException`.
