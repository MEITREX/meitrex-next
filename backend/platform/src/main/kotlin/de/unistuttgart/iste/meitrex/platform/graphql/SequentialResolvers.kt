package de.unistuttgart.iste.meitrex.platform.graphql

import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.graphql.data.method.annotation.support.AnnotatedControllerConfigurer
import org.springframework.stereotype.Component

/**
 * Runs the resolvers of one request after each other on the request's own thread. Spring would run them in parallel on
 * virtual threads, which splits batches (more SQL statements for the same page) and lets a single request hold several
 * database connections.
 */
@Component
class SequentialResolvers : BeanPostProcessor {
    override fun postProcessBeforeInitialization(bean: Any, beanName: String): Any {
        if (bean is AnnotatedControllerConfigurer) bean.setBlockingMethodPredicate { false }
        return bean
    }
}
